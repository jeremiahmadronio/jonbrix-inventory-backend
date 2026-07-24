package com.jonbrix.inventory.archive.service;

import com.jonbrix.inventory.archive.dto.ArchivedInventoryItemResponse;
import com.jonbrix.inventory.catalog.model.Category;
import com.jonbrix.inventory.catalog.model.Product;
import com.jonbrix.inventory.catalog.model.Supplier;
import com.jonbrix.inventory.inventory.model.Inventory;
import com.jonbrix.inventory.inventory.repository.InventoryRepository;
import com.jonbrix.inventory.shared.audit.service.AuditRecorder;
import com.jonbrix.inventory.shared.dto.PagedResponse;
import com.jonbrix.inventory.shared.exception.BadRequestException;
import com.jonbrix.inventory.shared.exception.ResourceNotFoundException;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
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
 * Archive lifecycle for inventory items (and their linked product status).
 */
@Service
@RequiredArgsConstructor
public class InventoryArchiveService {

    private final InventoryRepository inventoryRepository;
    private final ArchiveSupport support;
    private final AuditRecorder auditRecorder;

    @Transactional(readOnly = true)
    public PagedResponse<ArchivedInventoryItemResponse> listArchivedInventory(
            String stage,
            int page,
            int size,
            String search
    ) {
        String normalizedStage = support.normalizeStage(stage);
        int safePage = ArchiveSupport.safePage(page);
        int safeSize = ArchiveSupport.safeSize(size);
        String query = ArchiveSupport.query(search);
        int retentionDays = support.readRetentionDays();

        Specification<Inventory> spec = (root, cq, cb) -> {
            Join<Inventory, Product> product = root.join("product");
            Join<Product, Category> category = product.join("category", JoinType.LEFT);
            Join<Product, Supplier> supplier = product.join("supplier", JoinType.LEFT);

            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.isNull(root.get("purgedAt")));
            predicates.add(cb.isNull(product.get("purgedAt")));
            predicates.add(cb.isFalse(product.get("isService")));

            if ("Archived".equals(normalizedStage)) {
                predicates.add(cb.equal(root.get("status"), "Archived"));
                predicates.add(cb.isNull(root.get("deletedAt")));
            } else {
                predicates.add(cb.equal(root.get("status"), "Deleted"));
            }

            if (!query.isEmpty()) {
                String pattern = "%" + query + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(product.get("productName")), pattern),
                        cb.like(cb.lower(product.get("sku")), pattern),
                        cb.like(cb.lower(category.get("categoryName")), pattern),
                        cb.like(cb.lower(supplier.get("supplierName")), pattern)
                ));
            }

            return cb.and(predicates.toArray(Predicate[]::new));
        };

        Sort sort = "Deleted".equals(normalizedStage)
                ? Sort.by(Sort.Order.desc("deletedAt"), Sort.Order.desc("updatedAt"))
                : Sort.by(Sort.Order.desc("updatedAt"));

        Page<Inventory> result = inventoryRepository.findAll(
                spec,
                PageRequest.of(safePage - 1, safeSize, sort)
        );

        OffsetDateTime now = OffsetDateTime.now();
        List<ArchivedInventoryItemResponse> items = result.getContent().stream()
                .map(inv -> toArchivedInventoryResponse(inv, normalizedStage, retentionDays, now))
                .toList();

        return PagedResponse.<ArchivedInventoryItemResponse>builder()
                .items(items)
                .page(safePage)
                .size(safeSize)
                .totalItems(result.getTotalElements())
                .totalPages(Math.max(1, result.getTotalPages()))
                .build();
    }

    @Transactional
    public void restoreInventory(Long inventoryId, String actorUsername) {
        Inventory inv = inventoryRepository.findByIdWithRelationsNotPurged(inventoryId)
                .orElseThrow(() -> new ResourceNotFoundException("Archived or deleted inventory item not found."));

        if (!"Archived".equals(inv.getStatus()) && !"Deleted".equals(inv.getStatus())) {
            throw new BadRequestException("Inventory item is already active.");
        }

        Product product = inv.getProduct();
        inv.setStatus("Active");
        inv.setDeletedAt(null);
        if (product.getPurgedAt() == null) {
            product.setStatus("Active");
            product.setDeletedAt(null);
        }
        inventoryRepository.save(inv);

        auditRecorder.recordByActor(
                actorUsername,
                "RESTORE_INVENTORY",
                "inventory",
                inventoryId,
                "Restored inventory item to active: " + product.getProductName() + " (" + product.getSku() + ")"
        );
    }

    @Transactional
    public void moveInventoryToTrash(Long inventoryId, String actorUsername) {
        Inventory inv = inventoryRepository.findByIdWithRelationsNotPurged(inventoryId)
                .orElseThrow(() -> new ResourceNotFoundException("Archived inventory item not found."));

        if (!"Archived".equals(inv.getStatus()) && !"Active".equals(inv.getStatus())) {
            throw new BadRequestException("Inventory item is already in the Deleted Folder.");
        }

        OffsetDateTime now = OffsetDateTime.now();
        Product product = inv.getProduct();
        inv.setStatus("Deleted");
        inv.setDeletedAt(now);
        if (product.getPurgedAt() == null) {
            product.setStatus("Deleted");
            product.setDeletedAt(now);
        }
        inventoryRepository.save(inv);

        auditRecorder.recordByActor(
                actorUsername,
                "TRASH_INVENTORY",
                "inventory",
                inventoryId,
                "Moved inventory item to Deleted Folder: " + product.getProductName() + " (" + product.getSku() + ")"
        );
    }

    @Transactional
    public void moveInventoryToArchive(Long inventoryId, String actorUsername) {
        Inventory inv = inventoryRepository.findByIdWithRelationsNotPurged(inventoryId)
                .orElseThrow(() -> new ResourceNotFoundException("Deleted inventory item not found."));

        if (!"Deleted".equals(inv.getStatus()) && inv.getDeletedAt() == null) {
            throw new BadRequestException("Only items in the Deleted Folder can be moved to Archive.");
        }

        Product product = inv.getProduct();
        inv.setStatus("Archived");
        inv.setDeletedAt(null);
        if (product.getPurgedAt() == null) {
            product.setStatus("Archived");
            product.setDeletedAt(null);
        }
        inventoryRepository.save(inv);

        auditRecorder.recordByActor(
                actorUsername,
                "ARCHIVE_INVENTORY",
                "inventory",
                inventoryId,
                "Moved inventory item from Deleted Folder to Archive: " + product.getProductName() + " (" + product.getSku() + ")"
        );
    }

    @Transactional
    public void permanentDeleteInventory(Long inventoryId, String actorUsername) {
        Inventory inv = inventoryRepository.findByIdWithRelationsNotPurged(inventoryId)
                .orElseThrow(() -> new ResourceNotFoundException("Deleted inventory item not found."));

        if (!"Deleted".equals(inv.getStatus())) {
            throw new BadRequestException("Only items in the Deleted Folder can be permanently deleted.");
        }

        OffsetDateTime now = OffsetDateTime.now();
        Product product = inv.getProduct();
        if (inv.getDeletedAt() == null) {
            inv.setDeletedAt(now);
        }
        inv.setPurgedAt(now);
        inventoryRepository.save(inv);

        auditRecorder.recordByActor(
                actorUsername,
                "PERMANENT_DELETE_INVENTORY",
                "inventory",
                inventoryId,
                "Permanently deleted inventory item: " + product.getProductName() + " (" + product.getSku() + ")"
        );
    }

    private ArchivedInventoryItemResponse toArchivedInventoryResponse(
            Inventory inv,
            String stage,
            int retentionDays,
            OffsetDateTime now
    ) {
        Product p = inv.getProduct();
        OffsetDateTime effectiveDeletedAt = inv.getDeletedAt() != null ? inv.getDeletedAt() : inv.getUpdatedAt();
        ArchiveSupport.RetentionInfo retention =
                ArchiveSupport.retention(stage, effectiveDeletedAt, retentionDays, now);

        return ArchivedInventoryItemResponse.builder()
                .inventoryId(inv.getInventoryId())
                .productId(p.getProductId())
                .productName(p.getProductName())
                .sku(p.getSku())
                .categoryName(p.getCategory() != null ? p.getCategory().getCategoryName() : "Uncategorized")
                .supplierName(p.getSupplier() != null ? p.getSupplier().getSupplierName() : null)
                .quantity(inv.getQuantity())
                .unitOfMeasurement(p.getUnitOfMeasurement())
                .status(inv.getStatus())
                .updatedAt(inv.getUpdatedAt())
                .deletedAt("Deleted".equals(stage) ? effectiveDeletedAt : null)
                .daysRemaining(retention.daysRemaining())
                .scheduledDeleteDate(retention.scheduledDeleteDate())
                .build();
    }
}
