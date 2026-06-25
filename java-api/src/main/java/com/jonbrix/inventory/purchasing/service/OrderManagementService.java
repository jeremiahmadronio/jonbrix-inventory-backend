package com.jonbrix.inventory.purchasing.service;

import com.jonbrix.inventory.auth.model.User;
import com.jonbrix.inventory.auth.repository.UserRepository;
import com.jonbrix.inventory.catalog.model.Product;
import com.jonbrix.inventory.catalog.model.Supplier;
import com.jonbrix.inventory.catalog.repository.ProductRepository;
import com.jonbrix.inventory.catalog.repository.SupplierRepository;
import com.jonbrix.inventory.inventory.model.Inventory;
import com.jonbrix.inventory.inventory.model.InventoryStockEvent;
import com.jonbrix.inventory.inventory.repository.InventoryRepository;
import com.jonbrix.inventory.inventory.repository.InventoryStockEventRepository;
import com.jonbrix.inventory.purchasing.dto.CreatePurchaseOrderRequest;
import com.jonbrix.inventory.purchasing.dto.CustomerReturnRowResponse;
import com.jonbrix.inventory.purchasing.dto.OrdersKpiResponse;
import com.jonbrix.inventory.purchasing.dto.PurchaseOrderDetailsResponse;
import com.jonbrix.inventory.purchasing.dto.PurchaseOrderItemResponse;
import com.jonbrix.inventory.purchasing.dto.PurchaseOrderRowResponse;
import com.jonbrix.inventory.purchasing.dto.SupplierReturnRowResponse;
import com.jonbrix.inventory.purchasing.dto.VoidPurchaseOrderRequest;
import com.jonbrix.inventory.purchasing.model.PurchaseOrder;
import com.jonbrix.inventory.purchasing.model.PurchaseOrderItem;
import com.jonbrix.inventory.purchasing.repository.PurchaseOrderRepository;
import com.jonbrix.inventory.returns.model.CustomerReturn;
import com.jonbrix.inventory.returns.model.CustomerReturnItem;
import com.jonbrix.inventory.returns.model.SupplierReturn;
import com.jonbrix.inventory.returns.model.SupplierReturnItem;
import com.jonbrix.inventory.returns.repository.CustomerReturnRepository;
import com.jonbrix.inventory.returns.repository.SupplierReturnRepository;
import com.jonbrix.inventory.shared.audit.model.AuditLog;
import com.jonbrix.inventory.shared.audit.repository.AuditLogRepository;
import com.jonbrix.inventory.shared.dto.PagedResponse;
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

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class OrderManagementService {

    private final PurchaseOrderRepository purchaseOrderRepository;
    private final SupplierReturnRepository supplierReturnRepository;
    private final CustomerReturnRepository customerReturnRepository;
    private final SupplierRepository supplierRepository;
    private final ProductRepository productRepository;
    private final InventoryRepository inventoryRepository;
    private final InventoryStockEventRepository stockEventRepository;
    private final UserRepository userRepository;
    private final AuditLogRepository auditLogRepository;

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

    @Transactional(readOnly = true)
    public PurchaseOrderDetailsResponse getPurchaseOrderDetails(Long orderId) {
        PurchaseOrder order = purchaseOrderRepository.findActiveByIdWithRelations(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Purchase order not found."));
        return toOrderDetails(order);
    }

    @Transactional
    public PurchaseOrderDetailsResponse createPurchaseOrder(
            CreatePurchaseOrderRequest request,
            String actorUsername
    ) {
        Supplier supplier = supplierRepository.findById(request.getSupplierId())
                .filter(s -> s.getDeletedAt() == null
                        && s.getPurgedAt() == null
                        && "Active".equalsIgnoreCase(s.getStatus()))
                .orElseThrow(() -> new ResourceNotFoundException("Selected active supplier not found."));

        if (request.getExpectedDelivery().isBefore(LocalDate.now())) {
            throw new BadRequestException("Expected delivery date cannot be in the past.");
        }

        User actor = resolveActor(actorUsername);
        String orderCode = generateNextOrderCode();
        String trimmedNotes = request.getNotes() == null || request.getNotes().isBlank()
                ? null
                : request.getNotes().trim();

        PurchaseOrder order = PurchaseOrder.builder()
                .orderCode(orderCode)
                .supplier(supplier)
                .createdBy(actor)
                .status("Pending")
                .expectedDelivery(request.getExpectedDelivery())
                .notes(trimmedNotes)
                .build();

        Set<Long> seenProductIds = new HashSet<>();
        for (CreatePurchaseOrderRequest.OrderItemRequest itemReq : request.getItems()) {
            if (!seenProductIds.add(itemReq.getProductId())) {
                throw new BadRequestException("Duplicate product detected in order items.");
            }

            Product product = productRepository.findActiveByIdWithRelations(itemReq.getProductId())
                    .filter(p -> !"Archived".equalsIgnoreCase(p.getStatus()))
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "Product #" + itemReq.getProductId() + " not found."
                    ));

            if (Boolean.TRUE.equals(product.getIsService())) {
                throw new BadRequestException(
                        "'" + product.getProductName() + "' is a service and cannot be ordered."
                );
            }

            if (product.getSupplier() != null
                    && !product.getSupplier().getSupplierId().equals(supplier.getSupplierId())) {
                throw new BadRequestException(
                        "'" + product.getProductName() + "' does not belong to supplier '"
                                + supplier.getSupplierName() + "'."
                );
            }

            BigDecimal scaledPrice = itemReq.getUnitPrice().setScale(2, RoundingMode.HALF_UP);
            order.getItems().add(PurchaseOrderItem.builder()
                    .purchaseOrder(order)
                    .product(product)
                    .quantity(itemReq.getQuantity())
                    .purchaseUnit(itemReq.getPurchaseUnit().trim())
                    .conversionRate(itemReq.getConversionRate())
                    .unitPrice(scaledPrice)
                    .build());
        }

        PurchaseOrder saved = purchaseOrderRepository.save(order);
        recordAudit(actor, "CREATE_PURCHASE_ORDER", saved.getOrderId(),
                "Created purchase order " + saved.getOrderCode() + " for " + supplier.getSupplierName());

        return toOrderDetails(saved);
    }

    @Transactional
    public PurchaseOrderDetailsResponse receivePurchaseOrder(Long orderId, String actorUsername) {
        PurchaseOrder order = purchaseOrderRepository.findActiveByIdWithRelations(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Purchase order not found."));

        if (!"Pending".equalsIgnoreCase(order.getStatus())
                && !"Partial".equalsIgnoreCase(order.getStatus())) {
            throw new BadRequestException(
                    "Only Pending or Partial orders can be marked as Received."
            );
        }

        User actor = resolveActor(actorUsername);
        order.setStatus("Received");
        purchaseOrderRepository.save(order);

        for (PurchaseOrderItem item : order.getItems()) {
            int baseUnits = item.getQuantity() * item.getConversionRate();
            Inventory inv = inventoryRepository.findByProductProductId(item.getProduct().getProductId())
                    .orElseGet(() -> inventoryRepository.save(Inventory.builder()
                            .product(item.getProduct())
                            .quantity(0)
                            .expected(0)
                            .actual(0)
                            .reorderLevel(10)
                            .status("Active")
                            .build()));

            int qtyBefore = inv.getQuantity();
            int actualBefore = inv.getActual();
            int qtyAfter = qtyBefore + baseUnits;

            inv.setQuantity(qtyAfter);
            inv.setExpected(inv.getExpected() + baseUnits);
            inv.setActual(qtyAfter);
            Inventory savedInv = inventoryRepository.save(inv);

            stockEventRepository.save(InventoryStockEvent.builder()
                    .inventory(savedInv)
                    .eventType("ORDER_RECEIVED")
                    .quantityBefore(qtyBefore)
                    .quantityAfter(qtyAfter)
                    .actualBefore(actualBefore)
                    .actualAfter(qtyAfter)
                    .referenceType("PURCHASE_ORDER")
                    .referenceId(order.getOrderCode())
                    .reason("Received from " + order.getSupplier().getSupplierName()
                            + " (" + item.getQuantity() + " " + item.getPurchaseUnit() + ")")
                    .createdBy(actor)
                    .build());
        }

        recordAudit(actor, "RECEIVE_PURCHASE_ORDER", orderId,
                "Received purchase order " + order.getOrderCode() + " and updated inventory stock");

        return toOrderDetails(order);
    }

    @Transactional
    public PurchaseOrderDetailsResponse voidPurchaseOrder(
            Long orderId,
            VoidPurchaseOrderRequest request,
            String actorUsername
    ) {
        PurchaseOrder order = purchaseOrderRepository.findActiveByIdWithRelations(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Purchase order not found."));

        if (!"Pending".equalsIgnoreCase(order.getStatus())) {
            throw new BadRequestException("Only Pending orders can be voided.");
        }

        User actor = resolveActor(actorUsername);
        order.setStatus("Voided");
        order.setVoidedBy(actor);
        order.setVoidedAt(OffsetDateTime.now());
        order.setVoidReason(request.getReason().trim());
        PurchaseOrder saved = purchaseOrderRepository.save(order);

        recordAudit(actor, "VOID_PURCHASE_ORDER", orderId,
                "Voided purchase order " + saved.getOrderCode() + ": " + saved.getVoidReason());

        return toOrderDetails(saved);
    }

    @Transactional
    public void archivePurchaseOrder(Long orderId, String actorUsername) {
        PurchaseOrder order = purchaseOrderRepository.findActiveByIdWithRelations(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Purchase order not found."));

        if ("Archived".equalsIgnoreCase(order.getStatus())) {
            throw new BadRequestException("Purchase order is already archived.");
        }

        if (!"Deleted".equalsIgnoreCase(order.getStatus())) {
            order.setPreviousStatus(order.getStatus());
        }
        order.setStatus("Archived");
        purchaseOrderRepository.save(order);
        recordAudit(resolveActor(actorUsername), "ARCHIVE_PURCHASE_ORDER", orderId,
                "Archived purchase order " + order.getOrderCode());
    }

    @Transactional
    public void moveOrderToTrash(Long orderId, String actorUsername) {
        PurchaseOrder order = purchaseOrderRepository.findActiveByIdWithRelations(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Purchase order not found."));

        if (!"Archived".equalsIgnoreCase(order.getStatus())
                && !"Deleted".equalsIgnoreCase(order.getStatus())) {
            order.setPreviousStatus(order.getStatus());
        }
        order.setStatus("Deleted");
        order.setDeletedAt(OffsetDateTime.now());
        purchaseOrderRepository.save(order);
        recordAudit(resolveActor(actorUsername), "TRASH_PURCHASE_ORDER", orderId,
                "Moved purchase order to trash: " + order.getOrderCode());
    }

    private String generateNextOrderCode() {
        long next = purchaseOrderRepository.findMaxOrderId() + 1;
        for (int attempt = 0; attempt < 50; attempt++) {
            String candidate = String.format("PO-%06d", next + attempt);
            if (!purchaseOrderRepository.existsByOrderCode(candidate)) {
                return candidate;
            }
        }
        return "PO-" + System.currentTimeMillis();
    }

    private PurchaseOrderDetailsResponse toOrderDetails(PurchaseOrder order) {
        int totalItems = 0;
        int totalBaseUnits = 0;
        BigDecimal totalAmount = BigDecimal.ZERO;
        List<PurchaseOrderItemResponse> itemResponses = new ArrayList<>();

        for (PurchaseOrderItem item : order.getItems()) {
            int qty = item.getQuantity() != null ? item.getQuantity() : 0;
            int conv = item.getConversionRate() != null ? item.getConversionRate() : 1;
            int baseUnits = qty * conv;
            BigDecimal price = item.getUnitPrice() != null ? item.getUnitPrice() : BigDecimal.ZERO;
            BigDecimal lineTotal = price.multiply(BigDecimal.valueOf(qty)).setScale(2, RoundingMode.HALF_UP);

            totalItems += qty;
            totalBaseUnits += baseUnits;
            totalAmount = totalAmount.add(lineTotal);

            itemResponses.add(PurchaseOrderItemResponse.builder()
                    .itemId(item.getItemId())
                    .productId(item.getProduct().getProductId())
                    .sku(item.getProduct().getSku())
                    .productName(item.getProduct().getProductName())
                    .unitOfMeasurement(item.getProduct().getUnitOfMeasurement())
                    .quantity(qty)
                    .purchaseUnit(item.getPurchaseUnit())
                    .conversionRate(conv)
                    .totalBaseUnits(baseUnits)
                    .unitPrice(price)
                    .lineTotal(lineTotal)
                    .build());
        }

        return PurchaseOrderDetailsResponse.builder()
                .orderId(order.getOrderId())
                .orderCode(order.getOrderCode())
                .supplierId(order.getSupplier().getSupplierId())
                .supplierName(order.getSupplier().getSupplierName())
                .status(order.getStatus())
                .expectedDelivery(order.getExpectedDelivery())
                .notes(order.getNotes())
                .createdByName(order.getCreatedBy() != null ? order.getCreatedBy().getFullName() : "System")
                .createdAt(order.getCreatedAt())
                .voidedByName(order.getVoidedBy() != null ? order.getVoidedBy().getFullName() : null)
                .voidedAt(order.getVoidedAt())
                .voidReason(order.getVoidReason())
                .totalItems(totalItems)
                .totalBaseUnits(totalBaseUnits)
                .totalAmount(totalAmount)
                .items(itemResponses)
                .build();
    }

    private User resolveActor(String actorUsername) {
        return actorUsername == null ? null
                : userRepository.findActiveByUsernameIgnoreCase(actorUsername).orElse(null);
    }

    private void recordAudit(User actor, String action, Long entityId, String details) {
        auditLogRepository.save(AuditLog.builder()
                .user(actor)
                .action(action)
                .entityType("purchase_order")
                .entityId(entityId)
                .details(details)
                .build());
    }
}
