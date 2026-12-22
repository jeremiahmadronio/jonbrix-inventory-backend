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
import com.jonbrix.inventory.purchasing.dto.OrdersKpiResponse;
import com.jonbrix.inventory.purchasing.dto.PurchaseOrderDetailsResponse;
import com.jonbrix.inventory.purchasing.dto.PurchaseOrderItemResponse;
import com.jonbrix.inventory.purchasing.dto.PurchaseOrderRowResponse;
import com.jonbrix.inventory.purchasing.dto.VoidPurchaseOrderRequest;
import com.jonbrix.inventory.purchasing.model.PurchaseOrder;
import com.jonbrix.inventory.purchasing.model.PurchaseOrderItem;
import com.jonbrix.inventory.purchasing.repository.PurchaseOrderRepository;
import com.jonbrix.inventory.returns.repository.CustomerReturnRepository;
import com.jonbrix.inventory.returns.repository.SupplierReturnRepository;
import com.jonbrix.inventory.shared.audit.service.AuditRecorder;
import com.jonbrix.inventory.shared.dto.PagedResponse;
import com.jonbrix.inventory.shared.exception.BadRequestException;
import com.jonbrix.inventory.shared.exception.ResourceNotFoundException;
import com.jonbrix.inventory.shared.notification.service.NotificationService;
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

/**
 * Manages purchase orders: the KPI summary, paginated listing, order details, and
 * the create / receive (stock intake) / void / archive / trash lifecycle. Returns
 * browsing lives in {@link ReturnsQueryService}.
 */
@Service
@RequiredArgsConstructor
public class OrderManagementService {

    /** Store operating timezone, used when filtering by date. */
    private static final ZoneOffset STORE_OFFSET = ZoneOffset.ofHours(8);

    private final PurchaseOrderRepository purchaseOrderRepository;
    private final SupplierReturnRepository supplierReturnRepository;
    private final CustomerReturnRepository customerReturnRepository;
    private final SupplierRepository supplierRepository;
    private final ProductRepository productRepository;
    private final InventoryRepository inventoryRepository;
    private final InventoryStockEventRepository stockEventRepository;
    private final UserRepository userRepository;
    private final AuditRecorder auditRecorder;
    private final NotificationService notificationService;

    /** Returns the orders KPI summary: order, supplier-return, and customer-return counts. */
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

    /**
     * Lists purchase orders with pagination and optional status/supplier/date/search filters.
     *
     * @param page       1-based page number
     * @param size       page size (capped at 100)
     * @param status     optional status filter
     * @param supplierId optional supplier filter
     * @param fromDate   optional inclusive lower bound on creation date
     * @param toDate     optional inclusive upper bound on creation date
     * @param search     optional free-text filter on order code/supplier/status
     * @return the paged purchase-order rows
     */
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
                OffsetDateTime start = fromDate.atStartOfDay().atOffset(STORE_OFFSET);
                predicates.add(cb.greaterThanOrEqualTo(root.get("createdAt"), start));
            }
            if (toDate != null) {
                OffsetDateTime end = toDate.plusDays(1).atStartOfDay().atOffset(STORE_OFFSET);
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

    /** Returns a purchase order's full details with its items. */
    @Transactional(readOnly = true)
    public PurchaseOrderDetailsResponse getPurchaseOrderDetails(Long orderId) {
        PurchaseOrder order = purchaseOrderRepository.findActiveByIdWithRelations(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Purchase order not found."));
        return toOrderDetails(order);
    }

    /**
     * Creates a purchase order after validating the supplier and each product line
     * (no duplicates, orderable, belongs to the supplier).
     *
     * @param request       the order to create
     * @param actorUsername the acting user, resolved for the order and audit log
     * @return the created order's details
     */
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
        auditRecorder.record(actor, "CREATE_PURCHASE_ORDER", "purchase_order", saved.getOrderId(),
                "Created purchase order " + saved.getOrderCode() + " for " + supplier.getSupplierName());

        return toOrderDetails(saved);
    }

    /**
     * Marks a Pending/Partial order as Received and increases inventory stock for
     * each line (converted to base units), recording a stock event per line.
     *
     * @param orderId       the order to receive
     * @param actorUsername the acting user, resolved for the stock events and audit log
     * @return the updated order's details
     */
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

        auditRecorder.record(actor, "RECEIVE_PURCHASE_ORDER", "purchase_order", orderId,
                "Received purchase order " + order.getOrderCode() + " and updated inventory stock");

        notificationService.notifyPurchaseOrderReceived(
                order.getOrderCode(),
                order.getSupplier().getSupplierName(),
                order.getItems().size());

        return toOrderDetails(order);
    }

    /**
     * Voids a Pending purchase order with a reason.
     *
     * @param orderId       the order to void
     * @param request       the void reason
     * @param actorUsername the acting user, resolved for the void record and audit log
     * @return the updated order's details
     */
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

        auditRecorder.record(actor, "VOID_PURCHASE_ORDER", "purchase_order", orderId,
                "Voided purchase order " + saved.getOrderCode() + ": " + saved.getVoidReason());

        return toOrderDetails(saved);
    }

    /** Moves a purchase order to the Archived state, remembering its previous status. */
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
        auditRecorder.record(resolveActor(actorUsername), "ARCHIVE_PURCHASE_ORDER", "purchase_order", orderId,
                "Archived purchase order " + order.getOrderCode());
    }

    /** Moves a purchase order to Trash (soft delete). */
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
        auditRecorder.record(resolveActor(actorUsername), "TRASH_PURCHASE_ORDER", "purchase_order", orderId,
                "Moved purchase order to trash: " + order.getOrderCode());
    }

    /** Maps a purchase order to its list row. */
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

    /** Generates the next unique {@code PO-} order code. */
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

    /** Maps a purchase order to its full details payload with computed totals. */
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

    /** Normalises a status filter to its raw value, or null for "all". */
    private String normalizeFilter(String raw) {
        if (raw == null || raw.isBlank() || "ALL".equalsIgnoreCase(raw.trim())) {
            return null;
        }
        return raw.trim();
    }

    /** Resolves the acting user, or null when anonymous. */
    private User resolveActor(String actorUsername) {
        return actorUsername == null ? null
                : userRepository.findActiveByUsernameIgnoreCase(actorUsername).orElse(null);
    }
}
