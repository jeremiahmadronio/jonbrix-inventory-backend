package com.jonbrix.inventory.returns.service;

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
import com.jonbrix.inventory.returns.dto.CreateCustomerReturnRequest;
import com.jonbrix.inventory.returns.dto.CreateSupplierReturnRequest;
import com.jonbrix.inventory.returns.dto.CustomerReturnDetailsResponse;
import com.jonbrix.inventory.returns.dto.ReturnableInvoiceOption;
import com.jonbrix.inventory.returns.dto.SupplierReturnDetailsResponse;
import com.jonbrix.inventory.returns.model.CustomerReturn;
import com.jonbrix.inventory.returns.model.CustomerReturnItem;
import com.jonbrix.inventory.returns.model.SupplierReturn;
import com.jonbrix.inventory.returns.model.SupplierReturnItem;
import com.jonbrix.inventory.returns.repository.CustomerReturnRepository;
import com.jonbrix.inventory.returns.repository.SupplierReturnRepository;
import com.jonbrix.inventory.sales.model.Sale;
import com.jonbrix.inventory.sales.model.SoldItem;
import com.jonbrix.inventory.sales.repository.SaleRepository;
import com.jonbrix.inventory.shared.audit.model.AuditLog;
import com.jonbrix.inventory.shared.audit.repository.AuditLogRepository;
import com.jonbrix.inventory.shared.exception.BadRequestException;
import com.jonbrix.inventory.shared.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class ReturnManagementService {

    private final SupplierReturnRepository supplierReturnRepository;
    private final CustomerReturnRepository customerReturnRepository;
    private final SupplierRepository supplierRepository;
    private final ProductRepository productRepository;
    private final InventoryRepository inventoryRepository;
    private final InventoryStockEventRepository stockEventRepository;
    private final SaleRepository saleRepository;
    private final UserRepository userRepository;
    private final AuditLogRepository auditLogRepository;

    // ── Supplier Returns ────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public SupplierReturnDetailsResponse getSupplierReturnDetails(Long returnId) {
        SupplierReturn sr = supplierReturnRepository.findActiveByIdWithRelations(returnId)
                .orElseThrow(() -> new ResourceNotFoundException("Supplier return not found."));
        return toSupplierReturnDetails(sr);
    }

    @Transactional
    public SupplierReturnDetailsResponse createSupplierReturn(
            CreateSupplierReturnRequest request,
            String actorUsername
    ) {
        Supplier supplier = supplierRepository.findById(request.getSupplierId())
                .filter(s -> s.getDeletedAt() == null
                        && s.getPurgedAt() == null
                        && !"Archived".equalsIgnoreCase(s.getStatus()))
                .orElseThrow(() -> new ResourceNotFoundException("Selected supplier not found."));

        boolean bypassInventory = Boolean.TRUE.equals(request.getBypassInventory());
        SupplierReturn sr = SupplierReturn.builder()
                .supplier(supplier)
                .status("Pending")
                .reason(request.getReason().trim())
                .bypassInventory(bypassInventory)
                .build();

        Set<Long> seenProducts = new HashSet<>();
        for (CreateSupplierReturnRequest.ItemRequest itemReq : request.getItems()) {
            if (!seenProducts.add(itemReq.getProductId())) {
                throw new BadRequestException("Duplicate product detected in return items.");
            }

            Product product = productRepository.findActiveByIdWithRelations(itemReq.getProductId())
                    .filter(p -> !"Archived".equalsIgnoreCase(p.getStatus()))
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "Product #" + itemReq.getProductId() + " not found."
                    ));

            if (Boolean.TRUE.equals(product.getIsService())) {
                throw new BadRequestException("Services cannot be returned to supplier.");
            }
            if (product.getSupplier() != null
                    && !product.getSupplier().getSupplierId().equals(supplier.getSupplierId())) {
                throw new BadRequestException(
                        "'" + product.getProductName() + "' does not belong to supplier '"
                                + supplier.getSupplierName() + "'."
                );
            }

            if (!bypassInventory) {
                int currentStock = inventoryRepository.findByProductProductId(product.getProductId())
                        .map(Inventory::getQuantity)
                        .orElse(0);
                if (itemReq.getQuantity() > currentStock) {
                    throw new BadRequestException(
                            "Return quantity for '" + product.getProductName()
                                    + "' exceeds current stock (" + currentStock + ")."
                    );
                }
            }

            sr.getItems().add(SupplierReturnItem.builder()
                    .supplierReturn(sr)
                    .product(product)
                    .quantity(itemReq.getQuantity())
                    .build());
        }

        SupplierReturn saved = supplierReturnRepository.save(sr);
        recordAudit(resolveActor(actorUsername), "CREATE_SUPPLIER_RETURN", "supplier_return",
                saved.getReturnId(),
                "Created supplier return " + formatSrCode(saved.getReturnId())
                        + " for " + supplier.getSupplierName());

        return toSupplierReturnDetails(saved);
    }

    @Transactional
    public SupplierReturnDetailsResponse approveSupplierReturn(Long returnId, String actorUsername) {
        SupplierReturn sr = supplierReturnRepository.findActiveByIdWithRelations(returnId)
                .orElseThrow(() -> new ResourceNotFoundException("Supplier return not found."));

        if (!"Pending".equalsIgnoreCase(sr.getStatus())) {
            throw new BadRequestException("Only Pending supplier returns can be approved.");
        }

        User actor = resolveActor(actorUsername);
        boolean bypass = Boolean.TRUE.equals(sr.getBypassInventory());

        if (!bypass) {
            for (SupplierReturnItem item : sr.getItems()) {
                Inventory inv = inventoryRepository.findByProductProductId(item.getProduct().getProductId())
                        .orElseThrow(() -> new BadRequestException(
                                "Inventory record missing for '" + item.getProduct().getProductName() + "'."
                        ));
                if (item.getQuantity() > inv.getQuantity()) {
                    throw new BadRequestException(
                            "Cannot deduct " + item.getQuantity() + " from '"
                                    + item.getProduct().getProductName()
                                    + "' (current stock: " + inv.getQuantity() + ")."
                    );
                }

                int qtyBefore = inv.getQuantity();
                int actualBefore = inv.getActual();
                int qtyAfter = qtyBefore - item.getQuantity();
                inv.setQuantity(qtyAfter);
                inv.setActual(qtyAfter);
                Inventory savedInv = inventoryRepository.save(inv);

                stockEventRepository.save(InventoryStockEvent.builder()
                        .inventory(savedInv)
                        .eventType("SUPPLIER_RETURN")
                        .quantityBefore(qtyBefore)
                        .quantityAfter(qtyAfter)
                        .actualBefore(actualBefore)
                        .actualAfter(qtyAfter)
                        .referenceType("SUPPLIER_RETURN")
                        .referenceId(formatSrCode(sr.getReturnId()))
                        .reason("Returned to " + sr.getSupplier().getSupplierName() + ": " + sr.getReason())
                        .createdBy(actor)
                        .build());
            }
        }

        sr.setStatus("Approved");
        sr.setApprovedBy(actor);
        sr.setResolvedAt(OffsetDateTime.now());
        SupplierReturn saved = supplierReturnRepository.save(sr);

        recordAudit(actor, "APPROVE_SUPPLIER_RETURN", "supplier_return", returnId,
                "Approved supplier return " + formatSrCode(returnId));

        return toSupplierReturnDetails(saved);
    }

    @Transactional
    public SupplierReturnDetailsResponse rejectSupplierReturn(Long returnId, String actorUsername) {
        SupplierReturn sr = supplierReturnRepository.findActiveByIdWithRelations(returnId)
                .orElseThrow(() -> new ResourceNotFoundException("Supplier return not found."));

        if (!"Pending".equalsIgnoreCase(sr.getStatus())) {
            throw new BadRequestException("Only Pending supplier returns can be rejected.");
        }

        User actor = resolveActor(actorUsername);
        sr.setStatus("Rejected");
        sr.setApprovedBy(actor);
        sr.setResolvedAt(OffsetDateTime.now());
        SupplierReturn saved = supplierReturnRepository.save(sr);

        recordAudit(actor, "REJECT_SUPPLIER_RETURN", "supplier_return", returnId,
                "Rejected supplier return " + formatSrCode(returnId));

        return toSupplierReturnDetails(saved);
    }

    @Transactional
    public void archiveSupplierReturn(Long returnId, String actorUsername) {
        SupplierReturn sr = supplierReturnRepository.findActiveByIdWithRelations(returnId)
                .orElseThrow(() -> new ResourceNotFoundException("Supplier return not found."));
        if (!"Archived".equalsIgnoreCase(sr.getStatus())
                && !"Deleted".equalsIgnoreCase(sr.getStatus())) {
            sr.setPreviousStatus(sr.getStatus());
        }
        sr.setStatus("Archived");
        supplierReturnRepository.save(sr);
        recordAudit(resolveActor(actorUsername), "ARCHIVE_SUPPLIER_RETURN", "supplier_return",
                returnId, "Archived supplier return " + formatSrCode(returnId));
    }

    @Transactional
    public void moveSupplierReturnToTrash(Long returnId, String actorUsername) {
        SupplierReturn sr = supplierReturnRepository.findActiveByIdWithRelations(returnId)
                .orElseThrow(() -> new ResourceNotFoundException("Supplier return not found."));
        if (!"Archived".equalsIgnoreCase(sr.getStatus())
                && !"Deleted".equalsIgnoreCase(sr.getStatus())) {
            sr.setPreviousStatus(sr.getStatus());
        }
        sr.setStatus("Deleted");
        sr.setDeletedAt(OffsetDateTime.now());
        supplierReturnRepository.save(sr);
        recordAudit(resolveActor(actorUsername), "TRASH_SUPPLIER_RETURN", "supplier_return",
                returnId, "Moved supplier return to trash: " + formatSrCode(returnId));
    }

    // ── Customer Returns ────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<ReturnableInvoiceOption> listReturnableInvoices() {
        return saleRepository.findReturnableSalesWithItems().stream()
                .limit(50)
                .map(sale -> ReturnableInvoiceOption.builder()
                        .invoiceId(sale.getInvoiceId())
                        .invoiceNumber(String.format("INV-%06d", sale.getInvoiceId()))
                        .invoiceDate(sale.getInvoiceDate())
                        .items(sale.getItems().stream()
                                .filter(si -> !Boolean.TRUE.equals(si.getProduct().getIsService()))
                                .map(si -> ReturnableInvoiceOption.SoldLine.builder()
                                        .productId(si.getProduct().getProductId())
                                        .sku(si.getProduct().getSku())
                                        .productName(si.getProduct().getProductName())
                                        .unitOfMeasurement(si.getProduct().getUnitOfMeasurement())
                                        .quantity(si.getQuantity())
                                        .unitPrice(si.getUnitPrice())
                                        .build())
                                .toList())
                        .build())
                .filter(opt -> !opt.getItems().isEmpty())
                .toList();
    }

    @Transactional(readOnly = true)
    public CustomerReturnDetailsResponse getCustomerReturnDetails(Long returnId) {
        CustomerReturn cr = customerReturnRepository.findActiveByIdWithRelations(returnId)
                .orElseThrow(() -> new ResourceNotFoundException("Customer return not found."));
        return toCustomerReturnDetails(cr);
    }

    @Transactional
    public CustomerReturnDetailsResponse createCustomerReturn(
            CreateCustomerReturnRequest request,
            String actorUsername
    ) {
        Sale sale = saleRepository.findById(request.getInvoiceId())
                .filter(s -> s.getVoidedAt() == null && !"Voided".equalsIgnoreCase(s.getStatus()))
                .orElseThrow(() -> new ResourceNotFoundException("Selected sales invoice not found."));

        Map<Long, Integer> soldQtyByProduct = new HashMap<>();
        for (SoldItem si : sale.getItems()) {
            soldQtyByProduct.merge(si.getProduct().getProductId(), si.getQuantity(), Integer::sum);
        }

        String returnType = normalizeReturnType(request.getReturnType());
        BigDecimal refund = request.getRefundAmount().setScale(2, RoundingMode.HALF_UP);

        CustomerReturn cr = CustomerReturn.builder()
                .rmaNumber(generateNextRmaNumber())
                .sale(sale)
                .returnDate(LocalDate.now())
                .returnType(returnType)
                .status("Pending")
                .reason(request.getReason().trim())
                .refundAmount(refund)
                .build();

        Set<Long> seenProducts = new HashSet<>();
        for (CreateCustomerReturnRequest.ItemRequest itemReq : request.getItems()) {
            if (!seenProducts.add(itemReq.getProductId())) {
                throw new BadRequestException("Duplicate product detected in return items.");
            }
            Integer maxSold = soldQtyByProduct.get(itemReq.getProductId());
            if (maxSold == null) {
                throw new BadRequestException("Selected product is not on the chosen invoice.");
            }
            if (itemReq.getQuantity() > maxSold) {
                throw new BadRequestException(
                        "Return quantity exceeds purchased quantity (" + maxSold + ")."
                );
            }
            Product product = productRepository.findById(itemReq.getProductId())
                    .orElseThrow(() -> new ResourceNotFoundException("Product not found."));

            cr.getItems().add(CustomerReturnItem.builder()
                    .customerReturn(cr)
                    .product(product)
                    .quantity(itemReq.getQuantity())
                    .isDefective(Boolean.TRUE.equals(itemReq.getIsDefective()))
                    .isDamaged(Boolean.TRUE.equals(itemReq.getIsDamaged()))
                    .build());
        }

        CustomerReturn saved = customerReturnRepository.save(cr);
        User actor = resolveActor(actorUsername);
        recordAudit(actor, "CREATE_CUSTOMER_RETURN", "customer_return",
                saved.getReturnId(),
                "Created customer return " + saved.getRmaNumber());

        if (Boolean.TRUE.equals(request.getAutoApprove())) {
            applyCustomerReturnApproval(saved, actor);
            saved.setStatus("Approved");
            saved = customerReturnRepository.save(saved);
            recordAudit(actor, "APPROVE_CUSTOMER_RETURN", "customer_return",
                    saved.getReturnId(),
                    "Processed and approved customer return " + saved.getRmaNumber()
                            + " (" + saved.getReturnType() + ")");
        }

        return toCustomerReturnDetails(saved);
    }

    @Transactional
    public CustomerReturnDetailsResponse approveCustomerReturn(Long returnId, String actorUsername) {
        CustomerReturn cr = customerReturnRepository.findActiveByIdWithRelations(returnId)
                .orElseThrow(() -> new ResourceNotFoundException("Customer return not found."));

        if (!"Pending".equalsIgnoreCase(cr.getStatus())) {
            throw new BadRequestException("Only Pending customer returns can be approved.");
        }

        User actor = resolveActor(actorUsername);
        applyCustomerReturnApproval(cr, actor);

        cr.setStatus("Approved");
        CustomerReturn saved = customerReturnRepository.save(cr);

        recordAudit(actor, "APPROVE_CUSTOMER_RETURN", "customer_return", returnId,
                "Approved customer return " + saved.getRmaNumber());

        return toCustomerReturnDetails(saved);
    }

    private void applyCustomerReturnApproval(CustomerReturn cr, User actor) {
        boolean isExchange = "Exchange".equalsIgnoreCase(cr.getReturnType());

        for (CustomerReturnItem item : cr.getItems()) {
            Product product = item.getProduct();
            if (product == null || Boolean.TRUE.equals(product.getIsService())) {
                continue;
            }
            boolean sellable = !Boolean.TRUE.equals(item.getIsDefective())
                    && !Boolean.TRUE.equals(item.getIsDamaged());

            Inventory inv = inventoryRepository.findByProductProductId(product.getProductId())
                    .orElse(null);
            if (inv == null) {
                continue;
            }

            if (isExchange) {
                // Good condition exchange: +qty returned, -qty replacement -> net 0 stock change.
                // Defective/damaged exchange: returned unit is non-sellable, deduct replacement unit from shelf.
                if (sellable) {
                    continue;
                }
                int qtyBefore = inv.getQuantity() == null ? 0 : inv.getQuantity();
                int actualBefore = inv.getActual() == null ? qtyBefore : inv.getActual();
                if (qtyBefore < item.getQuantity()) {
                    throw new BadRequestException(
                            "Insufficient stock to exchange " + product.getProductName()
                                    + " (available: " + qtyBefore + ")."
                    );
                }
                int qtyAfter = qtyBefore - item.getQuantity();
                int actualAfter = Math.max(0, actualBefore - item.getQuantity());
                inv.setQuantity(qtyAfter);
                inv.setExpected(Math.max(0, (inv.getExpected() == null ? qtyBefore : inv.getExpected()) - item.getQuantity()));
                inv.setActual(actualAfter);
                Inventory savedInv = inventoryRepository.save(inv);

                stockEventRepository.save(InventoryStockEvent.builder()
                        .inventory(savedInv)
                        .eventType("CUSTOMER_EXCHANGE")
                        .quantityBefore(qtyBefore)
                        .quantityAfter(qtyAfter)
                        .actualBefore(actualBefore)
                        .actualAfter(actualAfter)
                        .referenceType("CUSTOMER_RETURN")
                        .referenceId(cr.getRmaNumber())
                        .reason("Replacement issued for defective/damaged exchange " + cr.getRmaNumber())
                        .createdBy(actor)
                        .build());
            } else {
                // Cash Refund: restock only Good Condition items; defective/damaged stays out of sellable stock.
                if (!sellable) {
                    continue;
                }
                int qtyBefore = inv.getQuantity() == null ? 0 : inv.getQuantity();
                int actualBefore = inv.getActual() == null ? qtyBefore : inv.getActual();
                int qtyAfter = qtyBefore + item.getQuantity();
                inv.setQuantity(qtyAfter);
                inv.setExpected((inv.getExpected() == null ? qtyBefore : inv.getExpected()) + item.getQuantity());
                inv.setActual(qtyAfter);
                Inventory savedInv = inventoryRepository.save(inv);

                stockEventRepository.save(InventoryStockEvent.builder()
                        .inventory(savedInv)
                        .eventType("CUSTOMER_RETURN")
                        .quantityBefore(qtyBefore)
                        .quantityAfter(qtyAfter)
                        .actualBefore(actualBefore)
                        .actualAfter(qtyAfter)
                        .referenceType("CUSTOMER_RETURN")
                        .referenceId(cr.getRmaNumber())
                        .reason("Restocked from customer return " + cr.getRmaNumber())
                        .createdBy(actor)
                        .build());
            }
        }

        // Update Sale status to Refunded when a Cash Refund is approved
        if (!isExchange && cr.getSale() != null) {
            Sale sale = cr.getSale();
            sale.setStatus("Refunded");
            saleRepository.save(sale);
        }
    }

    @Transactional
    public CustomerReturnDetailsResponse rejectCustomerReturn(Long returnId, String actorUsername) {
        CustomerReturn cr = customerReturnRepository.findActiveByIdWithRelations(returnId)
                .orElseThrow(() -> new ResourceNotFoundException("Customer return not found."));

        if (!"Pending".equalsIgnoreCase(cr.getStatus())) {
            throw new BadRequestException("Only Pending customer returns can be rejected.");
        }

        cr.setStatus("Rejected");
        CustomerReturn saved = customerReturnRepository.save(cr);
        recordAudit(resolveActor(actorUsername), "REJECT_CUSTOMER_RETURN", "customer_return",
                returnId, "Rejected customer return " + saved.getRmaNumber());

        return toCustomerReturnDetails(saved);
    }

    @Transactional
    public void archiveCustomerReturn(Long returnId, String actorUsername) {
        CustomerReturn cr = customerReturnRepository.findActiveByIdWithRelations(returnId)
                .orElseThrow(() -> new ResourceNotFoundException("Customer return not found."));
        if (!"Archived".equalsIgnoreCase(cr.getStatus())
                && !"Deleted".equalsIgnoreCase(cr.getStatus())) {
            cr.setPreviousStatus(cr.getStatus());
        }
        cr.setStatus("Archived");
        customerReturnRepository.save(cr);
        recordAudit(resolveActor(actorUsername), "ARCHIVE_CUSTOMER_RETURN", "customer_return",
                returnId, "Archived customer return " + cr.getRmaNumber());
    }

    @Transactional
    public void moveCustomerReturnToTrash(Long returnId, String actorUsername) {
        CustomerReturn cr = customerReturnRepository.findActiveByIdWithRelations(returnId)
                .orElseThrow(() -> new ResourceNotFoundException("Customer return not found."));
        if (!"Archived".equalsIgnoreCase(cr.getStatus())
                && !"Deleted".equalsIgnoreCase(cr.getStatus())) {
            cr.setPreviousStatus(cr.getStatus());
        }
        cr.setStatus("Deleted");
        cr.setDeletedAt(OffsetDateTime.now());
        customerReturnRepository.save(cr);
        recordAudit(resolveActor(actorUsername), "TRASH_CUSTOMER_RETURN", "customer_return",
                returnId, "Moved customer return to trash: " + cr.getRmaNumber());
    }

    // ── Helpers ─────────────────────────────────────────────────────────────────

    private String formatSrCode(Long returnId) {
        return String.format("SR-%06d", returnId);
    }

    private String generateNextRmaNumber() {
        long next = customerReturnRepository.findMaxReturnId() + 1;
        for (int attempt = 0; attempt < 50; attempt++) {
            String candidate = String.format("RMA-%06d", next + attempt);
            if (!customerReturnRepository.existsByRmaNumber(candidate)) {
                return candidate;
            }
        }
        return "RMA-" + System.currentTimeMillis();
    }

    private String normalizeReturnType(String raw) {
        String trimmed = raw.trim();
        if ("Refund".equalsIgnoreCase(trimmed)) return "Refund";
        if ("Exchange".equalsIgnoreCase(trimmed) || "Replacement".equalsIgnoreCase(trimmed)) {
            return "Exchange";
        }
        throw new BadRequestException("Return type must be Refund or Exchange.");
    }

    private SupplierReturnDetailsResponse toSupplierReturnDetails(SupplierReturn sr) {
        int totalItems = 0;
        List<SupplierReturnDetailsResponse.ItemDto> items = new ArrayList<>();
        for (SupplierReturnItem item : sr.getItems()) {
            int qty = item.getQuantity() != null ? item.getQuantity() : 0;
            totalItems += qty;
            items.add(SupplierReturnDetailsResponse.ItemDto.builder()
                    .itemId(item.getItemId())
                    .productId(item.getProduct().getProductId())
                    .sku(item.getProduct().getSku())
                    .productName(item.getProduct().getProductName())
                    .unitOfMeasurement(item.getProduct().getUnitOfMeasurement())
                    .quantity(qty)
                    .build());
        }

        return SupplierReturnDetailsResponse.builder()
                .returnId(sr.getReturnId())
                .returnCode(formatSrCode(sr.getReturnId()))
                .supplierId(sr.getSupplier().getSupplierId())
                .supplierName(sr.getSupplier().getSupplierName())
                .status(sr.getStatus())
                .reason(sr.getReason())
                .bypassInventory(Boolean.TRUE.equals(sr.getBypassInventory()))
                .approvedByName(sr.getApprovedBy() != null ? sr.getApprovedBy().getFullName() : null)
                .createdAt(sr.getCreatedAt())
                .resolvedAt(sr.getResolvedAt())
                .totalItems(totalItems)
                .items(items)
                .build();
    }

    private CustomerReturnDetailsResponse toCustomerReturnDetails(CustomerReturn cr) {
        int totalItems = 0;
        List<CustomerReturnDetailsResponse.ItemDto> items = new ArrayList<>();
        for (CustomerReturnItem item : cr.getItems()) {
            int qty = item.getQuantity() != null ? item.getQuantity() : 0;
            totalItems += qty;
            items.add(CustomerReturnDetailsResponse.ItemDto.builder()
                    .itemId(item.getItemId())
                    .productId(item.getProduct().getProductId())
                    .sku(item.getProduct().getSku())
                    .productName(item.getProduct().getProductName())
                    .unitOfMeasurement(item.getProduct().getUnitOfMeasurement())
                    .quantity(qty)
                    .isDefective(Boolean.TRUE.equals(item.getIsDefective()))
                    .isDamaged(Boolean.TRUE.equals(item.getIsDamaged()))
                    .build());
        }

        Long invoiceId = cr.getSale() != null ? cr.getSale().getInvoiceId() : null;
        return CustomerReturnDetailsResponse.builder()
                .returnId(cr.getReturnId())
                .rmaNumber(cr.getRmaNumber())
                .invoiceId(invoiceId)
                .invoiceNumber(invoiceId != null ? String.format("INV-%06d", invoiceId) : "—")
                .returnDate(cr.getReturnDate())
                .returnType(cr.getReturnType())
                .status(cr.getStatus())
                .reason(cr.getReason())
                .refundAmount(cr.getRefundAmount())
                .createdAt(cr.getCreatedAt())
                .totalItems(totalItems)
                .items(items)
                .build();
    }

    private User resolveActor(String actorUsername) {
        return actorUsername == null ? null
                : userRepository.findActiveByUsernameIgnoreCase(actorUsername).orElse(null);
    }

    private void recordAudit(User actor, String action, String entityType, Long entityId, String details) {
        auditLogRepository.save(AuditLog.builder()
                .user(actor)
                .action(action)
                .entityType(entityType)
                .entityId(entityId)
                .details(details)
                .build());
    }
}
