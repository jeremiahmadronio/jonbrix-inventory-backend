package com.jonbrix.inventory.inventory.service;

import com.jonbrix.inventory.auth.model.User;
import com.jonbrix.inventory.auth.repository.UserRepository;
import com.jonbrix.inventory.catalog.model.Product;
import com.jonbrix.inventory.inventory.dto.InventoryAdjustRequest;
import com.jonbrix.inventory.inventory.dto.InventoryBulkAdjustRequest;
import com.jonbrix.inventory.inventory.dto.InventoryDetailsResponse;
import com.jonbrix.inventory.inventory.dto.InventoryItemResponse;
import com.jonbrix.inventory.inventory.dto.InventoryPageResponse;
import com.jonbrix.inventory.inventory.dto.InventoryStockEventDto;
import com.jonbrix.inventory.inventory.model.Inventory;
import com.jonbrix.inventory.inventory.model.InventoryStockEvent;
import com.jonbrix.inventory.inventory.repository.InventoryRepository;
import com.jonbrix.inventory.inventory.repository.InventoryStockEventRepository;
import com.jonbrix.inventory.shared.audit.model.AuditLog;
import com.jonbrix.inventory.shared.audit.repository.AuditLogRepository;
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

@Service
@RequiredArgsConstructor
public class InventoryService {

    private final InventoryRepository inventoryRepository;
    private final InventoryStockEventRepository stockEventRepository;
    private final UserRepository userRepository;
    private final AuditLogRepository auditLogRepository;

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
                .map(this::toItemResponse)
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
                .stockStatus(computeStockStatus(inv.getQuantity(), inv.getReorderLevel()))
                .updatedAt(inv.getUpdatedAt())
                .events(events)
                .eventPage(safePage)
                .eventSize(safeSize)
                .eventTotalItems(eventResult.getTotalElements())
                .eventTotalPages(Math.max(1, eventResult.getTotalPages()))
                .build();
    }

    @Transactional
    public InventoryItemResponse adjustInventory(
            Long inventoryId,
            InventoryAdjustRequest request,
            String actorUsername
    ) {
        Inventory inv = inventoryRepository.findActiveByIdWithRelations(inventoryId)
                .orElseThrow(() -> new ResourceNotFoundException("Inventory item not found."));

        String type = request.getAdjustmentType() == null || request.getAdjustmentType().isBlank()
                ? "NONE"
                : request.getAdjustmentType().trim().toUpperCase();

        int qtyBefore = inv.getQuantity();
        int actualBefore = inv.getActual();
        int reorderBefore = inv.getReorderLevel();
        int newReorderLevel = request.getReorderLevel();
        String trimmedReason = request.getReason() == null ? "" : request.getReason().trim();

        int qtyAfter = qtyBefore;
        int actualAfter = actualBefore;
        String eventType = null;

        switch (type) {
            case "NONE" -> {
                // Only updating reorder level
            }
            case "RESTOCK" -> {
                int addQty = request.getQuantity() == null ? 0 : request.getQuantity();
                if (addQty <= 0) {
                    throw new BadRequestException("Restock quantity must be greater than 0.");
                }
                if (trimmedReason.isEmpty()) {
                    throw new BadRequestException("Reason for adjustment is required.");
                }
                qtyAfter = qtyBefore + addQty;
                actualAfter = qtyAfter;
                inv.setExpected(inv.getExpected() + addQty);
                eventType = "RESTOCK";
            }
            case "DEDUCT" -> {
                int deductQty = request.getQuantity() == null ? 0 : request.getQuantity();
                if (deductQty <= 0) {
                    throw new BadRequestException("Quantity to deduct must be greater than 0.");
                }
                if (deductQty > qtyBefore) {
                    throw new BadRequestException(
                            "Quantity to deduct cannot exceed current stock (" + qtyBefore + ")."
                    );
                }
                if (trimmedReason.isEmpty()) {
                    throw new BadRequestException("Reason for adjustment is required.");
                }
                qtyAfter = qtyBefore - deductQty;
                actualAfter = qtyAfter;
                eventType = "DEDUCT";
            }
            case "SET_ACTUAL" -> {
                if (request.getQuantity() == null || request.getQuantity() < 0) {
                    throw new BadRequestException("Physical count must be 0 or greater.");
                }
                if (trimmedReason.isEmpty()) {
                    throw new BadRequestException("Reason for physical recount is required.");
                }
                qtyAfter = request.getQuantity();
                actualAfter = qtyAfter;
                eventType = "PHYSICAL_COUNT";
            }
            default -> throw new BadRequestException("Invalid adjustment type: " + type);
        }

        boolean stockChanged = qtyAfter != qtyBefore || actualAfter != actualBefore;
        boolean reorderChanged = newReorderLevel != reorderBefore;

        if (!stockChanged && !reorderChanged) {
            return toItemResponse(inv);
        }

        inv.setQuantity(qtyAfter);
        inv.setActual(actualAfter);
        inv.setReorderLevel(newReorderLevel);
        Inventory saved = inventoryRepository.save(inv);

        User actor = resolveActor(actorUsername);

        if (stockChanged && eventType != null) {
            stockEventRepository.save(InventoryStockEvent.builder()
                    .inventory(saved)
                    .eventType(eventType)
                    .quantityBefore(qtyBefore)
                    .quantityAfter(qtyAfter)
                    .actualBefore(actualBefore)
                    .actualAfter(actualAfter)
                    .referenceType("MANUAL_ADJUSTMENT")
                    .reason(trimmedReason)
                    .createdBy(actor)
                    .build());
        } else if (reorderChanged) {
            stockEventRepository.save(InventoryStockEvent.builder()
                    .inventory(saved)
                    .eventType("REORDER_LEVEL")
                    .quantityBefore(qtyBefore)
                    .quantityAfter(qtyAfter)
                    .actualBefore(actualBefore)
                    .actualAfter(actualAfter)
                    .referenceType("REORDER_LEVEL")
                    .reason("Updated reorder level from " + reorderBefore + " to " + newReorderLevel)
                    .createdBy(actor)
                    .build());
        }

        String auditSummary = stockChanged
                ? "Adjusted stock for " + saved.getProduct().getProductName()
                        + " (" + qtyBefore + " -> " + qtyAfter + "): " + trimmedReason
                : "Updated reorder level for " + saved.getProduct().getProductName()
                        + " (" + reorderBefore + " -> " + newReorderLevel + ")";

        auditLogRepository.save(AuditLog.builder()
                .user(actor)
                .action("ADJUST_INVENTORY")
                .entityType("inventory")
                .entityId(saved.getInventoryId())
                .details(auditSummary)
                .build());

        return toItemResponse(saved);
    }

    @Transactional
    public void archiveInventory(Long inventoryId, String actorUsername) {
        Inventory inv = inventoryRepository.findActiveByIdWithRelations(inventoryId)
                .orElseThrow(() -> new ResourceNotFoundException("Inventory item not found."));

        Product product = inv.getProduct();
        inv.setStatus("Archived");
        product.setStatus("Archived");
        inventoryRepository.save(inv);

        auditLogRepository.save(AuditLog.builder()
                .user(resolveActor(actorUsername))
                .action("ARCHIVE_INVENTORY")
                .entityType("inventory")
                .entityId(inventoryId)
                .details("Archived inventory item: " + product.getProductName() + " (" + product.getSku() + ")")
                .build());
    }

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

        auditLogRepository.save(AuditLog.builder()
                .user(resolveActor(actorUsername))
                .action("TRASH_INVENTORY")
                .entityType("inventory")
                .entityId(inventoryId)
                .details("Moved inventory item to trash: " + product.getProductName() + " (" + product.getSku() + ")")
                .build());
    }

    @Transactional
    public int bulkAdjustInventory(InventoryBulkAdjustRequest request, String actorUsername) {
        User actor = resolveActor(actorUsername);
        int totalRestocked = 0;
        int totalDeducted = 0;

        for (InventoryBulkAdjustRequest.Item entry : request.getItems()) {
            Inventory inv = inventoryRepository.findActiveByIdWithRelations(entry.getInventoryId())
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "Inventory item #" + entry.getInventoryId() + " not found."
                    ));

            String type = entry.getAdjustmentType().trim().toUpperCase();
            int qty = entry.getQuantity();
            String reason = entry.getReason().trim();
            int qtyBefore = inv.getQuantity();
            int actualBefore = inv.getActual();
            int qtyAfter;
            String eventType;

            if ("RESTOCK".equals(type)) {
                qtyAfter = qtyBefore + qty;
                inv.setExpected(inv.getExpected() + qty);
                totalRestocked += qty;
                eventType = "RESTOCK";
            } else if ("DEDUCT".equals(type)) {
                if (qty > qtyBefore) {
                    throw new BadRequestException(
                            "Cannot deduct " + qty + " from '" + inv.getProduct().getProductName()
                                    + "' (current stock: " + qtyBefore + ")."
                    );
                }
                qtyAfter = qtyBefore - qty;
                totalDeducted += qty;
                eventType = "DEDUCT";
            } else {
                throw new BadRequestException("Invalid bulk adjustment type: " + type);
            }

            inv.setQuantity(qtyAfter);
            inv.setActual(qtyAfter);
            Inventory saved = inventoryRepository.save(inv);

            stockEventRepository.save(InventoryStockEvent.builder()
                    .inventory(saved)
                    .eventType(eventType)
                    .quantityBefore(qtyBefore)
                    .quantityAfter(qtyAfter)
                    .actualBefore(actualBefore)
                    .actualAfter(qtyAfter)
                    .referenceType("BULK_ADJUSTMENT")
                    .reason(reason)
                    .createdBy(actor)
                    .build());
        }

        auditLogRepository.save(AuditLog.builder()
                .user(actor)
                .action("BULK_ADJUST_INVENTORY")
                .entityType("inventory")
                .entityId(null)
                .details("Bulk adjusted " + request.getItems().size()
                        + " item(s): +" + totalRestocked + " restocked, -" + totalDeducted + " deducted")
                .build());

        return request.getItems().size();
    }

    private InventoryItemResponse toItemResponse(Inventory inv) {
        Product p = inv.getProduct();
        return InventoryItemResponse.builder()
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
                .stockStatus(computeStockStatus(inv.getQuantity(), inv.getReorderLevel()))
                .updatedAt(inv.getUpdatedAt())
                .build();
    }

    private String computeStockStatus(int quantity, int reorderLevel) {
        if (quantity <= 0) {
            return "Out of Stock";
        }
        if (quantity <= reorderLevel) {
            return "Low Stock";
        }
        return "Normal Stock";
    }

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

    private User resolveActor(String actorUsername) {
        return actorUsername == null ? null
                : userRepository.findActiveByUsernameIgnoreCase(actorUsername).orElse(null);
    }
}
