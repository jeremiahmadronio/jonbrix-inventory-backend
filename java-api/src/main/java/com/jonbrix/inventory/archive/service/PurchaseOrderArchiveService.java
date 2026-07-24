package com.jonbrix.inventory.archive.service;

import com.jonbrix.inventory.archive.dto.ArchivedOrderItemResponse;
import com.jonbrix.inventory.catalog.model.Supplier;
import com.jonbrix.inventory.inventory.repository.InventoryStockEventRepository;
import com.jonbrix.inventory.purchasing.model.PurchaseOrder;
import com.jonbrix.inventory.purchasing.model.PurchaseOrderItem;
import com.jonbrix.inventory.purchasing.repository.PurchaseOrderRepository;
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
 * Archive lifecycle for purchase orders.
 */
@Service
@RequiredArgsConstructor
public class PurchaseOrderArchiveService {

    private final PurchaseOrderRepository purchaseOrderRepository;
    private final InventoryStockEventRepository stockEventRepository;
    private final ArchiveSupport support;
    private final AuditRecorder auditRecorder;

    @Transactional(readOnly = true)
    public PagedResponse<ArchivedOrderItemResponse> listArchivedOrders(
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

        Specification<PurchaseOrder> spec = (root, cq, cb) -> {
            Join<PurchaseOrder, Supplier> supplier = root.join("supplier", JoinType.LEFT);

            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.isNull(root.get("purgedAt")));

            if ("Archived".equals(normalizedStage)) {
                predicates.add(cb.equal(root.get("status"), "Archived"));
                predicates.add(cb.isNull(root.get("deletedAt")));
            } else {
                predicates.add(cb.equal(root.get("status"), "Deleted"));
            }

            if (!query.isEmpty()) {
                String pattern = "%" + query + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("orderCode")), pattern),
                        cb.like(cb.lower(supplier.get("supplierName")), pattern)
                ));
            }

            return cb.and(predicates.toArray(Predicate[]::new));
        };

        Sort sort = "Deleted".equals(normalizedStage)
                ? Sort.by(Sort.Order.desc("deletedAt"), Sort.Order.desc("createdAt"))
                : Sort.by(Sort.Order.desc("createdAt"));

        Page<PurchaseOrder> result = purchaseOrderRepository.findAll(
                spec,
                PageRequest.of(safePage - 1, safeSize, sort)
        );

        OffsetDateTime now = OffsetDateTime.now();
        List<ArchivedOrderItemResponse> items = result.getContent().stream()
                .map(o -> toArchivedOrderResponse(o, normalizedStage, retentionDays, now))
                .toList();

        return PagedResponse.<ArchivedOrderItemResponse>builder()
                .items(items)
                .page(safePage)
                .size(safeSize)
                .totalItems(result.getTotalElements())
                .totalPages(Math.max(1, result.getTotalPages()))
                .build();
    }

    @Transactional
    public void restoreOrder(Long orderId, String actorUsername) {
        PurchaseOrder order = purchaseOrderRepository.findByIdWithRelationsNotPurged(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Archived or deleted purchase order not found."));

        if (!"Archived".equals(order.getStatus()) && !"Deleted".equals(order.getStatus())) {
            throw new BadRequestException("Purchase order is already active.");
        }

        String restoredStatus;
        if (order.getPreviousStatus() != null
                && !order.getPreviousStatus().isBlank()
                && !"Archived".equalsIgnoreCase(order.getPreviousStatus())
                && !"Deleted".equalsIgnoreCase(order.getPreviousStatus())) {
            restoredStatus = order.getPreviousStatus();
        } else if (order.getVoidedAt() != null) {
            restoredStatus = "Voided";
        } else if (stockEventRepository.existsByReferenceTypeAndReferenceId("PURCHASE_ORDER", order.getOrderCode())) {
            restoredStatus = "Received";
        } else {
            restoredStatus = "Pending";
        }

        order.setStatus(restoredStatus);
        order.setPreviousStatus(null);
        order.setDeletedAt(null);
        purchaseOrderRepository.save(order);

        auditRecorder.recordByActor(
                actorUsername,
                "RESTORE_PURCHASE_ORDER",
                "purchase_order",
                orderId,
                "Restored purchase order " + order.getOrderCode() + " as " + restoredStatus
        );
    }

    @Transactional
    public void moveOrderToTrash(Long orderId, String actorUsername) {
        PurchaseOrder order = purchaseOrderRepository.findByIdWithRelationsNotPurged(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Archived purchase order not found."));

        if ("Deleted".equals(order.getStatus())) {
            throw new BadRequestException("Purchase order is already in the Deleted Folder.");
        }

        if (!"Archived".equalsIgnoreCase(order.getStatus())) {
            order.setPreviousStatus(order.getStatus());
        }
        order.setStatus("Deleted");
        order.setDeletedAt(OffsetDateTime.now());
        purchaseOrderRepository.save(order);

        auditRecorder.recordByActor(
                actorUsername,
                "TRASH_PURCHASE_ORDER",
                "purchase_order",
                orderId,
                "Moved purchase order to Deleted Folder: " + order.getOrderCode()
        );
    }

    @Transactional
    public void moveOrderToArchive(Long orderId, String actorUsername) {
        PurchaseOrder order = purchaseOrderRepository.findByIdWithRelationsNotPurged(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Deleted purchase order not found."));

        if (!"Deleted".equals(order.getStatus()) && order.getDeletedAt() == null) {
            throw new BadRequestException("Only items in the Deleted Folder can be moved to Archive.");
        }

        order.setStatus("Archived");
        order.setDeletedAt(null);
        purchaseOrderRepository.save(order);

        auditRecorder.recordByActor(
                actorUsername,
                "ARCHIVE_PURCHASE_ORDER",
                "purchase_order",
                orderId,
                "Moved purchase order from Deleted Folder to Archive: " + order.getOrderCode()
        );
    }

    @Transactional
    public void permanentDeleteOrder(Long orderId, String actorUsername) {
        PurchaseOrder order = purchaseOrderRepository.findByIdWithRelationsNotPurged(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Deleted purchase order not found."));

        if (!"Deleted".equals(order.getStatus())) {
            throw new BadRequestException("Only items in the Deleted Folder can be permanently deleted.");
        }

        OffsetDateTime now = OffsetDateTime.now();
        if (order.getDeletedAt() == null) {
            order.setDeletedAt(now);
        }
        order.setPurgedAt(now);
        purchaseOrderRepository.save(order);

        auditRecorder.recordByActor(
                actorUsername,
                "PERMANENT_DELETE_PURCHASE_ORDER",
                "purchase_order",
                orderId,
                "Permanently deleted purchase order: " + order.getOrderCode()
        );
    }

    private ArchivedOrderItemResponse toArchivedOrderResponse(
            PurchaseOrder o,
            String stage,
            int retentionDays,
            OffsetDateTime now
    ) {
        OffsetDateTime effectiveDeletedAt = o.getDeletedAt() != null ? o.getDeletedAt() : o.getCreatedAt();
        ArchiveSupport.RetentionInfo retention =
                ArchiveSupport.retention(stage, effectiveDeletedAt, retentionDays, now);

        int totalItems = 0;
        if (o.getItems() != null) {
            for (PurchaseOrderItem item : o.getItems()) {
                totalItems += item.getQuantity() != null ? item.getQuantity() : 0;
            }
        }

        return ArchivedOrderItemResponse.builder()
                .orderId(o.getOrderId())
                .orderCode(o.getOrderCode())
                .supplierName(o.getSupplier() != null ? o.getSupplier().getSupplierName() : "—")
                .expectedDelivery(o.getExpectedDelivery())
                .totalItems(totalItems)
                .status(o.getStatus())
                .createdAt(o.getCreatedAt())
                .deletedAt("Deleted".equals(stage) ? effectiveDeletedAt : null)
                .daysRemaining(retention.daysRemaining())
                .scheduledDeleteDate(retention.scheduledDeleteDate())
                .build();
    }
}
