package com.jonbrix.inventory.archive.service;

import com.jonbrix.inventory.archive.dto.ArchivedProductItemResponse;
import com.jonbrix.inventory.catalog.model.Category;
import com.jonbrix.inventory.catalog.model.Product;
import com.jonbrix.inventory.catalog.model.Supplier;
import com.jonbrix.inventory.catalog.repository.ProductRepository;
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
 * Archive lifecycle for master products (and their linked inventory row).
 */
@Service
@RequiredArgsConstructor
public class ProductArchiveService {

    private final ProductRepository productRepository;
    private final InventoryRepository inventoryRepository;
    private final ArchiveSupport support;
    private final AuditRecorder auditRecorder;

    @Transactional(readOnly = true)
    public PagedResponse<ArchivedProductItemResponse> listArchivedProducts(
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

        Specification<Product> spec = (root, cq, cb) -> {
            Join<Product, Category> category = root.join("category", JoinType.LEFT);
            Join<Product, Supplier> supplier = root.join("supplier", JoinType.LEFT);

            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.isNull(root.get("purgedAt")));
            predicates.add(cb.isFalse(root.get("isService")));

            if ("Archived".equals(normalizedStage)) {
                predicates.add(cb.equal(root.get("status"), "Archived"));
                predicates.add(cb.isNull(root.get("deletedAt")));
            } else {
                predicates.add(cb.equal(root.get("status"), "Deleted"));
            }

            if (!query.isEmpty()) {
                String pattern = "%" + query + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("productName")), pattern),
                        cb.like(cb.lower(root.get("sku")), pattern),
                        cb.like(cb.lower(category.get("categoryName")), pattern),
                        cb.like(cb.lower(supplier.get("supplierName")), pattern)
                ));
            }

            return cb.and(predicates.toArray(Predicate[]::new));
        };

        Sort sort = "Deleted".equals(normalizedStage)
                ? Sort.by(Sort.Order.desc("deletedAt"), Sort.Order.desc("createdAt"))
                : Sort.by(Sort.Order.desc("createdAt"));

        Page<Product> result = productRepository.findAll(
                spec,
                PageRequest.of(safePage - 1, safeSize, sort)
        );

        OffsetDateTime now = OffsetDateTime.now();
        List<ArchivedProductItemResponse> items = result.getContent().stream()
                .map(p -> toArchivedProductResponse(p, normalizedStage, retentionDays, now))
                .toList();

        return PagedResponse.<ArchivedProductItemResponse>builder()
                .items(items)
                .page(safePage)
                .size(safeSize)
                .totalItems(result.getTotalElements())
                .totalPages(Math.max(1, result.getTotalPages()))
                .build();
    }

    @Transactional
    public void restoreProduct(Long productId, String actorUsername) {
        Product product = productRepository.findByIdWithRelationsNotPurged(productId)
                .orElseThrow(() -> new ResourceNotFoundException("Archived or deleted product not found."));

        if (!"Archived".equals(product.getStatus()) && !"Deleted".equals(product.getStatus())) {
            throw new BadRequestException("Product is already active.");
        }

        product.setStatus("Active");
        product.setDeletedAt(null);
        productRepository.save(product);

        inventoryRepository.findByProductProductId(productId).ifPresent(inv -> {
            if (inv.getPurgedAt() == null) {
                inv.setStatus("Active");
                inv.setDeletedAt(null);
                inventoryRepository.save(inv);
            }
        });

        auditRecorder.recordByActor(
                actorUsername,
                "RESTORE_PRODUCT",
                "product",
                productId,
                "Restored product to active: " + product.getProductName() + " (" + product.getSku() + ")"
        );
    }

    @Transactional
    public void moveProductToTrash(Long productId, String actorUsername) {
        Product product = productRepository.findByIdWithRelationsNotPurged(productId)
                .orElseThrow(() -> new ResourceNotFoundException("Archived product not found."));

        if (!"Archived".equals(product.getStatus()) && !"Active".equals(product.getStatus())) {
            throw new BadRequestException("Product is already in the Deleted Folder.");
        }

        OffsetDateTime now = OffsetDateTime.now();
        product.setStatus("Deleted");
        product.setDeletedAt(now);
        productRepository.save(product);

        inventoryRepository.findByProductProductId(productId).ifPresent(inv -> {
            if (inv.getPurgedAt() == null) {
                inv.setStatus("Deleted");
                inv.setDeletedAt(now);
                inventoryRepository.save(inv);
            }
        });

        auditRecorder.recordByActor(
                actorUsername,
                "TRASH_PRODUCT",
                "product",
                productId,
                "Moved product to Deleted Folder: " + product.getProductName() + " (" + product.getSku() + ")"
        );
    }

    @Transactional
    public void moveProductToArchive(Long productId, String actorUsername) {
        Product product = productRepository.findByIdWithRelationsNotPurged(productId)
                .orElseThrow(() -> new ResourceNotFoundException("Deleted product not found."));

        if (!"Deleted".equals(product.getStatus()) && product.getDeletedAt() == null) {
            throw new BadRequestException("Only items in the Deleted Folder can be moved to Archive.");
        }

        product.setStatus("Archived");
        product.setDeletedAt(null);
        productRepository.save(product);

        inventoryRepository.findByProductProductId(productId).ifPresent(inv -> {
            if (inv.getPurgedAt() == null) {
                inv.setStatus("Archived");
                inv.setDeletedAt(null);
                inventoryRepository.save(inv);
            }
        });

        auditRecorder.recordByActor(
                actorUsername,
                "ARCHIVE_PRODUCT",
                "product",
                productId,
                "Moved product from Deleted Folder to Archive: " + product.getProductName() + " (" + product.getSku() + ")"
        );
    }

    @Transactional
    public void permanentDeleteProduct(Long productId, String actorUsername) {
        Product product = productRepository.findByIdWithRelationsNotPurged(productId)
                .orElseThrow(() -> new ResourceNotFoundException("Deleted product not found."));

        if (!"Deleted".equals(product.getStatus())) {
            throw new BadRequestException("Only items in the Deleted Folder can be permanently deleted.");
        }

        OffsetDateTime now = OffsetDateTime.now();
        if (product.getDeletedAt() == null) {
            product.setDeletedAt(now);
        }
        product.setPurgedAt(now);
        productRepository.save(product);

        inventoryRepository.findByProductProductId(productId).ifPresent(inv -> {
            if (inv.getPurgedAt() == null) {
                inv.setStatus("Deleted");
                if (inv.getDeletedAt() == null) {
                    inv.setDeletedAt(now);
                }
                inv.setPurgedAt(now);
                inventoryRepository.save(inv);
            }
        });

        auditRecorder.recordByActor(
                actorUsername,
                "PERMANENT_DELETE_PRODUCT",
                "product",
                productId,
                "Permanently deleted product: " + product.getProductName() + " (" + product.getSku() + ")"
        );
    }

    private ArchivedProductItemResponse toArchivedProductResponse(
            Product p,
            String stage,
            int retentionDays,
            OffsetDateTime now
    ) {
        OffsetDateTime effectiveDeletedAt = p.getDeletedAt() != null ? p.getDeletedAt() : p.getCreatedAt();
        ArchiveSupport.RetentionInfo retention =
                ArchiveSupport.retention(stage, effectiveDeletedAt, retentionDays, now);

        return ArchivedProductItemResponse.builder()
                .productId(p.getProductId())
                .sku(p.getSku())
                .productName(p.getProductName())
                .categoryName(p.getCategory() != null ? p.getCategory().getCategoryName() : "Uncategorized")
                .supplierName(p.getSupplier() != null ? p.getSupplier().getSupplierName() : null)
                .unitPrice(p.getUnitPrice())
                .posPrice(p.getPosPrice())
                .unitOfMeasurement(p.getUnitOfMeasurement())
                .status(p.getStatus())
                .createdAt(p.getCreatedAt())
                .deletedAt("Deleted".equals(stage) ? effectiveDeletedAt : null)
                .daysRemaining(retention.daysRemaining())
                .scheduledDeleteDate(retention.scheduledDeleteDate())
                .build();
    }
}
