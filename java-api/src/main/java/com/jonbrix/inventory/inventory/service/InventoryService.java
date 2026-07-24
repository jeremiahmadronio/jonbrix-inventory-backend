package com.jonbrix.inventory.inventory.service;

import com.jonbrix.inventory.catalog.model.Product;
import com.jonbrix.inventory.inventory.dto.InventoryDetailsResponse;
import com.jonbrix.inventory.inventory.dto.InventoryItemResponse;
import com.jonbrix.inventory.inventory.dto.InventoryPageResponse;
import com.jonbrix.inventory.inventory.dto.InventoryStockEventDto;
import com.jonbrix.inventory.inventory.model.Inventory;
import com.jonbrix.inventory.inventory.model.InventoryStockEvent;
import com.jonbrix.inventory.inventory.repository.InventoryRepository;
import com.jonbrix.inventory.inventory.repository.InventoryStockEventRepository;
import com.jonbrix.inventory.shared.audit.service.AuditRecorder;
import com.jonbrix.inventory.shared.exception.BadRequestException;
import com.jonbrix.inventory.shared.exception.ResourceNotFoundException;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Read and lifecycle operations for inventory: paginated listing with stock
 * filters, item details with the stock-event history, and the archive/trash
 * transitions. Manual stock adjustments live in {@link InventoryAdjustmentService}.
 */
@Service
@RequiredArgsConstructor
public class InventoryService {

    private final InventoryRepository inventoryRepository;
    private final InventoryStockEventRepository stockEventRepository;
    private final AuditRecorder auditRecorder;
    private final InventoryMapper inventoryMapper;

    /**
     * Lists non-service inventory rows with optional category, stock-status, and
     * free-text (name/SKU) filters, plus aggregate stock counts.
     */
    @Transactional(readOnly = true)
    public InventoryPageResponse listInventory(
            int page,
            int size,
            Long categoryId,
            String stockStatus,
            String search
    ) {
        int safePage = Math.max(1, page);
        int safeSize = Math.min(Math.max(1, size), 100);
        String statusKey = normalizeStockStatusFilter(stockStatus);
        String query = search == null ? "" : search.trim().toLowerCase();

        Specification<Inventory> spec = (root, cq, cb) -> {
            Join<Inventory, Product> product = root.join("product");
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.isNull(root.get("deletedAt")));
            predicates.add(cb.isNull(root.get("purgedAt")));
            predicates.add(cb.isNull(product.get("deletedAt")));
            predicates.add(cb.isNull(product.get("purgedAt")));
            predicates.add(cb.notEqual(product.get("status"), "Archived"));
            predicates.add(cb.isFalse(product.get("isService")));

            if (categoryId != null) {
                predicates.add(cb.equal(product.get("category").get("categoryId"), categoryId));
            }
            if ("NORMAL".equals(statusKey)) {
                predicates.add(cb.greaterThan(root.get("quantity"), root.get("reorderLevel")));
            } else if ("LOW".equals(statusKey)) {
                predicates.add(cb.and(
                        cb.greaterThan(root.get("quantity"), 0),
                        cb.lessThanOrEqualTo(root.get("quantity"), root.get("reorderLevel"))
                ));
            } else if ("OUT".equals(statusKey)) {
                predicates.add(cb.lessThanOrEqualTo(root.get("quantity"), 0));
            }
            if (!query.isEmpty()) {
                String pattern = "%" + query + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(product.get("productName")), pattern),
                        cb.like(cb.lower(product.get("sku")), pattern)
                ));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        PageRequest pageable = PageRequest.of(
                safePage - 1,
                safeSize,
                Sort.by(Sort.Order.asc("quantity"), Sort.Order.desc("updatedAt"))
        );

        Page<Inventory> result = inventoryRepository.findAll(spec, pageable);
        List<InventoryItemResponse> items = result.getContent().stream()
                .map(inventoryMapper::toItemResponse)
                .toList();

        InventoryPageResponse.Summary summary = InventoryPageResponse.Summary.builder()
                .totalItems(inventoryRepository.countAllActiveItems())
                .normalStock(inventoryRepository.countNormalStockItems())
                .lowStock(inventoryRepository.countLowStockItems())
                .outOfStock(inventoryRepository.countOutOfStockItems())
                .build();

        return InventoryPageResponse.builder()
                .items(items)
                .page(safePage)
                .size(safeSize)
                .totalItems(result.getTotalElements())
                .totalPages(Math.max(1, result.getTotalPages()))
                .summary(summary)
                .build();
    }

    /** Returns full inventory details with a page of the item's stock-event history. */
    @Transactional(readOnly = true)
    public InventoryDetailsResponse getInventoryDetails(Long inventoryId, int eventPage, int eventSize) {
        Inventory inv = inventoryRepository.findActiveByIdWithRelations(inventoryId)
                .orElseThrow(() -> new ResourceNotFoundException("Inventory item not found."));

        int safePage = Math.max(1, eventPage);
        int safeSize = Math.min(Math.max(1, eventSize), 50);

        Page<InventoryStockEvent> eventResult = stockEventRepository.findPageByInventoryId(
                inventoryId,
                PageRequest.of(safePage - 1, safeSize)
        );

        List<InventoryStockEventDto> events = eventResult.getContent().stream()
                .map(e -> InventoryStockEventDto.builder()
                        .eventId(e.getEventId())
                        .eventType(e.getEventType())
                        .quantityBefore(e.getQuantityBefore())
                        .quantityAfter(e.getQuantityAfter())
                        .actualBefore(e.getActualBefore())
                        .actualAfter(e.getActualAfter())
                        .referenceType(e.getReferenceType())
                        .referenceId(e.getReferenceId())
                        .reason(e.getReason())
                        .createdByName(e.getCreatedBy() != null ? e.getCreatedBy().getFullName() : "System")
                        .createdAt(e.getCreatedAt())
                        .build())
                .toList();

        Product p = inv.getProduct();
        return InventoryDetailsResponse.builder()
                .inventoryId(inv.getInventoryId())
                .productId(p.getProductId())
                .sku(p.getSku())
                .productName(p.getProductName())
                .categoryId(p.getCategory().getCategoryId())
                .categoryName(p.getCategory().getCategoryName())
                .specificCategoryName(p.getSpecificCategory() != null ? p.getSpecificCategory().getName() : null)
                .supplierName(p.getSupplier() != null ? p.getSupplier().getSupplierName() : null)
                .unitOfMeasurement(p.getUnitOfMeasurement())
                .unitPrice(p.getUnitPrice())
                .posPrice(p.getPosPrice())
                .quantity(inv.getQuantity())
                .expected(inv.getExpected())
                .actual(inv.getActual())
                .reorderLevel(inv.getReorderLevel())
                .stockStatus(inventoryMapper.computeStockStatus(inv.getQuantity(), inv.getReorderLevel()))
                .updatedAt(inv.getUpdatedAt())
                .events(events)
                .eventPage(safePage)
                .eventSize(safeSize)
                .eventTotalItems(eventResult.getTotalElements())
                .eventTotalPages(Math.max(1, eventResult.getTotalPages()))
                .build();
    }

    /** Moves an inventory item and its product to the Archived state. */
    @Transactional
    public void archiveInventory(Long inventoryId, String actorUsername) {
        Inventory inv = inventoryRepository.findActiveByIdWithRelations(inventoryId)
                .orElseThrow(() -> new ResourceNotFoundException("Inventory item not found."));

        Product product = inv.getProduct();
        inv.setStatus("Archived");
        product.setStatus("Archived");
        inventoryRepository.save(inv);

        auditRecorder.recordByActor(actorUsername, "ARCHIVE_INVENTORY", "inventory", inventoryId,
                "Archived inventory item: " + product.getProductName() + " (" + product.getSku() + ")");
    }

    /** Moves an inventory item and its product to Trash (soft delete). */
    @Transactional
    public void moveToTrash(Long inventoryId, String actorUsername) {
        Inventory inv = inventoryRepository.findActiveByIdWithRelations(inventoryId)
                .orElseThrow(() -> new ResourceNotFoundException("Inventory item not found."));

        OffsetDateTime now = OffsetDateTime.now();
        Product product = inv.getProduct();
        inv.setStatus("Deleted");
        inv.setDeletedAt(now);
        product.setStatus("Deleted");
        product.setDeletedAt(now);
        inventoryRepository.save(inv);

        auditRecorder.recordByActor(actorUsername, "TRASH_INVENTORY", "inventory", inventoryId,
                "Moved inventory item to trash: " + product.getProductName() + " (" + product.getSku() + ")");
    }

    /** Normalises the stock-status filter to NORMAL/LOW/OUT, or null for all. */
    private String normalizeStockStatusFilter(String raw) {
        if (raw == null || raw.isBlank() || "ALL".equalsIgnoreCase(raw.trim())) {
            return null;
        }
        String upper = raw.trim().toUpperCase();
        return switch (upper) {
            case "NORMAL", "NORMAL STOCK", "IN_STOCK" -> "NORMAL";
            case "LOW", "LOW STOCK", "LOW_STOCK" -> "LOW";
            case "OUT", "OUT OF STOCK", "OUT_OF_STOCK" -> "OUT";
            default -> throw new BadRequestException("Invalid stock status filter.");
        };
    }
}
