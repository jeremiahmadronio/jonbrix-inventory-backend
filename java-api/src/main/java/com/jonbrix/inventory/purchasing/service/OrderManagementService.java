package com.jonbrix.inventory.purchasing.service;

import com.jonbrix.inventory.catalog.model.Supplier;
import com.jonbrix.inventory.purchasing.dto.CustomerReturnRowResponse;
import com.jonbrix.inventory.purchasing.dto.OrdersKpiResponse;
import com.jonbrix.inventory.purchasing.dto.PurchaseOrderRowResponse;
import com.jonbrix.inventory.purchasing.dto.SupplierReturnRowResponse;
import com.jonbrix.inventory.purchasing.model.PurchaseOrder;
import com.jonbrix.inventory.purchasing.model.PurchaseOrderItem;
import com.jonbrix.inventory.purchasing.repository.PurchaseOrderRepository;
import com.jonbrix.inventory.returns.model.CustomerReturn;
import com.jonbrix.inventory.returns.model.CustomerReturnItem;
import com.jonbrix.inventory.returns.model.SupplierReturn;
import com.jonbrix.inventory.returns.model.SupplierReturnItem;
import com.jonbrix.inventory.returns.repository.CustomerReturnRepository;
import com.jonbrix.inventory.returns.repository.SupplierReturnRepository;
import com.jonbrix.inventory.shared.dto.PagedResponse;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
public class OrderManagementService {

    private final PurchaseOrderRepository purchaseOrderRepository;
    private final SupplierReturnRepository supplierReturnRepository;
    private final CustomerReturnRepository customerReturnRepository;

    @Transactional(readOnly = true)
    public OrdersKpiResponse getKpiSummary() {
        return OrdersKpiResponse.builder()
                .totalOrders(purchaseOrderRepository.countNonArchived())
                .pendingOrders(purchaseOrderRepository.countByStatusNonDeleted("Pending"))
                .receivedOrders(purchaseOrderRepository.countByStatusNonDeleted("Received"))
                .supplierReturns(supplierReturnRepository.countNonArchived())
                .customerReturns(customerReturnRepository.countNonArchived())
                .build();
    }

    @Transactional(readOnly = true)
    public PagedResponse<PurchaseOrderRowResponse> listPurchaseOrders(
            int page,
            int size,
            String status,
            Long supplierId,
            LocalDate fromDate,
            LocalDate toDate,
            String search
    ) {
        int safePage = Math.max(1, page);
        int safeSize = Math.min(Math.max(1, size), 100);
        String statusFilter = normalizeFilter(status);
        String query = search == null ? "" : search.trim().toLowerCase();

        Specification<PurchaseOrder> spec = (root, cq, cb) -> {
            Join<PurchaseOrder, Supplier> supplier = root.join("supplier");
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.isNull(root.get("deletedAt")));
            predicates.add(cb.isNull(root.get("purgedAt")));
            predicates.add(cb.notEqual(root.get("status"), "Archived"));

            if (statusFilter != null) {
                predicates.add(cb.equal(cb.lower(root.get("status")), statusFilter.toLowerCase()));
            }
            if (supplierId != null) {
                predicates.add(cb.equal(supplier.get("supplierId"), supplierId));
            }
            if (fromDate != null) {
                OffsetDateTime start = fromDate.atStartOfDay().atOffset(ZoneOffset.ofHours(8));
                predicates.add(cb.greaterThanOrEqualTo(root.get("createdAt"), start));
            }
            if (toDate != null) {
                OffsetDateTime end = toDate.plusDays(1).atStartOfDay().atOffset(ZoneOffset.ofHours(8));
                predicates.add(cb.lessThan(root.get("createdAt"), end));
            }
            if (!query.isEmpty()) {
                String pattern = "%" + query + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("orderCode")), pattern),
                        cb.like(cb.lower(supplier.get("supplierName")), pattern),
                        cb.like(cb.lower(root.get("status")), pattern)
                ));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        PageRequest pageable = PageRequest.of(
                safePage - 1,
                safeSize,
                Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("orderId"))
        );

        Page<PurchaseOrder> result = purchaseOrderRepository.findAll(spec, pageable);
        List<PurchaseOrderRowResponse> items = result.getContent().stream()
                .map(this::toOrderRow)
                .toList();

        return PagedResponse.<PurchaseOrderRowResponse>builder()
                .items(items)
                .page(safePage)
                .size(safeSize)
                .totalItems(result.getTotalElements())
                .totalPages(Math.max(1, result.getTotalPages()))
                .build();
    }

    @Transactional(readOnly = true)
    public PagedResponse<SupplierReturnRowResponse> listSupplierReturns(
            int page,
            int size,
            String status,
            Long supplierId,
            LocalDate fromDate,
            LocalDate toDate,
            String search
    ) {
        int safePage = Math.max(1, page);
        int safeSize = Math.min(Math.max(1, size), 100);
        String statusFilter = normalizeFilter(status);
        String query = search == null ? "" : search.trim().toLowerCase();

        Specification<SupplierReturn> spec = (root, cq, cb) -> {
            Join<SupplierReturn, Supplier> supplier = root.join("supplier");
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.isNull(root.get("deletedAt")));
            predicates.add(cb.isNull(root.get("purgedAt")));
            predicates.add(cb.notEqual(root.get("status"), "Archived"));

            if (statusFilter != null) {
                predicates.add(cb.equal(cb.lower(root.get("status")), statusFilter.toLowerCase()));
            }
            if (supplierId != null) {
                predicates.add(cb.equal(supplier.get("supplierId"), supplierId));
            }
            if (fromDate != null) {
                OffsetDateTime start = fromDate.atStartOfDay().atOffset(ZoneOffset.ofHours(8));
                predicates.add(cb.greaterThanOrEqualTo(root.get("createdAt"), start));
            }
            if (toDate != null) {
                OffsetDateTime end = toDate.plusDays(1).atStartOfDay().atOffset(ZoneOffset.ofHours(8));
                predicates.add(cb.lessThan(root.get("createdAt"), end));
            }
            if (!query.isEmpty()) {
                String pattern = "%" + query + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(supplier.get("supplierName")), pattern),
                        cb.like(cb.lower(root.get("status")), pattern)
                ));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        PageRequest pageable = PageRequest.of(
                safePage - 1,
                safeSize,
                Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("returnId"))
        );

        Page<SupplierReturn> result = supplierReturnRepository.findAll(spec, pageable);
        List<SupplierReturnRowResponse> items = result.getContent().stream()
                .map(this::toSupplierReturnRow)
                .toList();

        return PagedResponse.<SupplierReturnRowResponse>builder()
                .items(items)
                .page(safePage)
                .size(safeSize)
                .totalItems(result.getTotalElements())
                .totalPages(Math.max(1, result.getTotalPages()))
                .build();
    }

    @Transactional(readOnly = true)
    public PagedResponse<CustomerReturnRowResponse> listCustomerReturns(
            int page,
            int size,
            String status,
            LocalDate fromDate,
            LocalDate toDate,
            String search
    ) {
        int safePage = Math.max(1, page);
        int safeSize = Math.min(Math.max(1, size), 100);
        String statusFilter = normalizeFilter(status);
        String query = search == null ? "" : search.trim().toLowerCase();

        Specification<CustomerReturn> spec = (root, cq, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.isNull(root.get("deletedAt")));
            predicates.add(cb.isNull(root.get("purgedAt")));
            predicates.add(cb.notEqual(root.get("status"), "Archived"));

            if (statusFilter != null) {
                predicates.add(cb.equal(cb.lower(root.get("status")), statusFilter.toLowerCase()));
            }
            if (fromDate != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("returnDate"), fromDate));
            }
            if (toDate != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("returnDate"), toDate));
            }
            if (!query.isEmpty()) {
                String pattern = "%" + query + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("rmaNumber")), pattern),
                        cb.like(cb.lower(root.get("returnType")), pattern),
                        cb.like(cb.lower(root.get("status")), pattern)
                ));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        PageRequest pageable = PageRequest.of(
                safePage - 1,
                safeSize,
                Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("returnId"))
        );

        Page<CustomerReturn> result = customerReturnRepository.findAll(spec, pageable);
        List<CustomerReturnRowResponse> items = result.getContent().stream()
                .map(this::toCustomerReturnRow)
                .toList();

        return PagedResponse.<CustomerReturnRowResponse>builder()
                .items(items)
                .page(safePage)
                .size(safeSize)
                .totalItems(result.getTotalElements())
                .totalPages(Math.max(1, result.getTotalPages()))
                .build();
    }

    private PurchaseOrderRowResponse toOrderRow(PurchaseOrder order) {
        int totalItems = 0;
        BigDecimal totalAmount = BigDecimal.ZERO;
        for (PurchaseOrderItem item : order.getItems()) {
            int qty = item.getQuantity() != null ? item.getQuantity() : 0;
            totalItems += qty;
            if (item.getUnitPrice() != null) {
                totalAmount = totalAmount.add(item.getUnitPrice().multiply(BigDecimal.valueOf(qty)));
            }
        }
        return PurchaseOrderRowResponse.builder()
                .orderId(order.getOrderId())
                .orderCode(order.getOrderCode())
                .supplierId(order.getSupplier().getSupplierId())
                .supplierName(order.getSupplier().getSupplierName())
                .createdAt(order.getCreatedAt())
                .expectedDelivery(order.getExpectedDelivery())
                .totalItems(totalItems)
                .totalAmount(totalAmount)
                .status(order.getStatus())
                .build();
    }

    private SupplierReturnRowResponse toSupplierReturnRow(SupplierReturn sr) {
        int totalItems = 0;
        for (SupplierReturnItem item : sr.getItems()) {
            totalItems += item.getQuantity() != null ? item.getQuantity() : 0;
        }
        return SupplierReturnRowResponse.builder()
                .returnId(sr.getReturnId())
                .returnCode(String.format("SR-%06d", sr.getReturnId()))
                .supplierId(sr.getSupplier().getSupplierId())
                .supplierName(sr.getSupplier().getSupplierName())
                .totalItems(totalItems)
                .reason(sr.getReason())
                .status(sr.getStatus())
                .createdAt(sr.getCreatedAt())
                .build();
    }

    private CustomerReturnRowResponse toCustomerReturnRow(CustomerReturn cr) {
        int totalItems = 0;
        for (CustomerReturnItem item : cr.getItems()) {
            totalItems += item.getQuantity() != null ? item.getQuantity() : 0;
        }
        String invoiceNumber = cr.getSale() != null && cr.getSale().getInvoiceId() != null
                ? String.format("INV-%06d", cr.getSale().getInvoiceId())
                : "—";
        return CustomerReturnRowResponse.builder()
                .returnId(cr.getReturnId())
                .rmaNumber(cr.getRmaNumber())
                .invoiceNumber(invoiceNumber)
                .returnDate(cr.getReturnDate())
                .returnType(cr.getReturnType())
                .totalItems(totalItems)
                .refundAmount(cr.getRefundAmount())
                .status(cr.getStatus())
                .createdAt(cr.getCreatedAt())
                .build();
    }

    private String normalizeFilter(String raw) {
        if (raw == null || raw.isBlank() || "ALL".equalsIgnoreCase(raw.trim())) {
            return null;
        }
        return raw.trim();
    }
}
