package com.jonbrix.inventory.sales.service;

import com.jonbrix.inventory.auth.model.User;
import com.jonbrix.inventory.auth.repository.UserRepository;
import com.jonbrix.inventory.catalog.model.Product;
import com.jonbrix.inventory.catalog.repository.ProductRepository;
import com.jonbrix.inventory.inventory.model.Inventory;
import com.jonbrix.inventory.inventory.model.InventoryStockEvent;
import com.jonbrix.inventory.inventory.repository.InventoryRepository;
import com.jonbrix.inventory.inventory.repository.InventoryStockEventRepository;
import com.jonbrix.inventory.mechanics.model.Mechanic;
import com.jonbrix.inventory.mechanics.repository.MechanicRepository;
import com.jonbrix.inventory.sales.dto.PosCatalogItemResponse;
import com.jonbrix.inventory.sales.dto.PosCheckoutRequest;
import com.jonbrix.inventory.sales.dto.PosCheckoutResponse;
import com.jonbrix.inventory.sales.model.CashDrawerShift;
import com.jonbrix.inventory.sales.model.Customer;
import com.jonbrix.inventory.sales.model.Payment;
import com.jonbrix.inventory.sales.model.PosTerminal;
import com.jonbrix.inventory.sales.model.Sale;
import com.jonbrix.inventory.sales.model.SoldItem;
import com.jonbrix.inventory.sales.repository.CustomerRepository;
import com.jonbrix.inventory.sales.repository.PosTerminalRepository;
import com.jonbrix.inventory.sales.repository.SaleRepository;
import com.jonbrix.inventory.shared.audit.service.AuditRecorder;
import com.jonbrix.inventory.shared.exception.BadRequestException;
import com.jonbrix.inventory.shared.exception.ResourceNotFoundException;
import com.jonbrix.inventory.shared.notification.service.NotificationService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Core point-of-sale operations: browsing the active catalog and mechanics, and
 * completing a checkout (stock deduction, payment and receipt). Cash-drawer
 * shift lifecycle is owned by {@link PosShiftService}.
 */
@Service
@RequiredArgsConstructor
public class PosService {

    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private static final BigDecimal DEFAULT_TAX_RATE = new BigDecimal("3");

    private final ProductRepository productRepository;
    private final InventoryRepository inventoryRepository;
    private final InventoryStockEventRepository stockEventRepository;
    private final MechanicRepository mechanicRepository;
    private final SaleRepository saleRepository;
    private final CustomerRepository customerRepository;
    private final PosTerminalRepository terminalRepository;
    private final UserRepository userRepository;
    private final PosShiftService posShiftService;
    private final AuditRecorder auditRecorder;
    private final NotificationService notificationService;

    /** Lists active catalog products (with current stock) for the POS grid. */
    @Transactional(readOnly = true)
    public List<PosCatalogItemResponse> getCatalog() {
        List<Product> products = productRepository.findAllActiveForPos();
        if (products.isEmpty()) {
            return List.of();
        }

        List<Long> productIds = products.stream().map(Product::getProductId).toList();
        Map<Long, Integer> stockByProductId = new HashMap<>();
        for (Inventory inv : inventoryRepository.findByProductProductIdIn(productIds)) {
            if (inv.getDeletedAt() == null && inv.getPurgedAt() == null) {
                stockByProductId.put(inv.getProduct().getProductId(), inv.getQuantity() == null ? 0 : inv.getQuantity());
            }
        }

        return products.stream()
                .map(p -> PosCatalogItemResponse.builder()
                        .productId(p.getProductId())
                        .sku(p.getSku())
                        .productName(p.getProductName())
                        .categoryId(p.getCategory() != null ? p.getCategory().getCategoryId() : null)
                        .categoryName(p.getCategory() != null ? p.getCategory().getCategoryName() : "Uncategorized")
                        .supplierId(p.getSupplier() != null ? p.getSupplier().getSupplierId() : null)
                        .supplierName(p.getSupplier() != null ? p.getSupplier().getSupplierName() : "—")
                        .unitOfMeasurement(p.getUnitOfMeasurement())
                        .stockQuantity(Boolean.TRUE.equals(p.getIsService())
                                ? 9999
                                : stockByProductId.getOrDefault(p.getProductId(), 0))
                        .posPrice(p.getPosPrice() != null
                                ? p.getPosPrice().setScale(2, RoundingMode.HALF_UP)
                                : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP))
                        .isService(Boolean.TRUE.equals(p.getIsService()))
                        .build())
                .toList();
    }

    /** Lists active mechanics that can be attached to service line items. */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> getActiveMechanics() {
        return mechanicRepository.findAllNonArchived().stream()
                .filter(m -> "Active".equalsIgnoreCase(m.getStatus()))
                .sorted((a, b) -> a.getFullName().compareToIgnoreCase(b.getFullName()))
                .map(m -> Map.<String, Object>of(
                        "mechanicId", m.getMechanicId(),
                        "fullName", m.getFullName()
                ))
                .toList();
    }

    /**
     * Completes a POS sale: validates the open shift and customer contact,
     * deducts inventory for non-service lines, records the payment, attaches an
     * invoice-coded stock event per item, and updates the drawer's cash sales.
     */
    @Transactional
    public PosCheckoutResponse checkout(PosCheckoutRequest request, String username) {
        User cashier = resolveUser(username);
        if (cashier == null) {
            throw new BadRequestException("Authenticated cashier not found.");
        }

        CashDrawerShift activeShift = posShiftService.requireOpenShift(cashier.getUserId());

        String paymentMethod = normalizePaymentMethod(request.getPaymentMethod());
        PosTerminal terminal = terminalRepository.findFirstByStatusOrderByTerminalIdAsc("Active").orElse(null);

        // Required contact number + optional customer name
        String rawCustomerName = request.getCustomerName() == null ? "" : request.getCustomerName().trim();
        String rawContact = request.getContactNumber() == null ? "" : request.getContactNumber().trim();
        if (!rawContact.matches("^09\\d{9}$")) {
            throw new BadRequestException("Please enter a valid 11-digit contact number (09XXXXXXXXX).");
        }
        String resolvedCustomerName = rawCustomerName.isEmpty() ? "Walk-in Customer" : rawCustomerName;
        Customer customer = customerRepository.save(Customer.builder()
                .fullName(resolvedCustomerName)
                .contactNumber(rawContact)
                .build());

        Sale sale = Sale.builder()
                .invoiceDate(LocalDate.now())
                .customer(customer)
                .user(cashier)
                .posTerminal(terminal)
                .status("Completed")
                .serviceCharge(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP))
                .build();

        BigDecimal subtotal = BigDecimal.ZERO;
        List<PosCheckoutResponse.ReceiptItem> receiptItems = new ArrayList<>();
        List<InventoryStockEvent> stockEvents = new ArrayList<>();

        for (PosCheckoutRequest.CheckoutItem itemReq : request.getItems()) {
            Product product = productRepository.findActiveByIdWithRelations(itemReq.getProductId())
                    .orElseThrow(() -> new ResourceNotFoundException("Product not found: #" + itemReq.getProductId()));

            boolean isService = Boolean.TRUE.equals(product.getIsService());
            int qty = itemReq.getQuantity();

            BigDecimal unitPrice = (itemReq.getCustomPrice() != null && itemReq.getCustomPrice().compareTo(BigDecimal.ZERO) >= 0)
                    ? itemReq.getCustomPrice().setScale(2, RoundingMode.HALF_UP)
                    : (product.getPosPrice() != null ? product.getPosPrice() : BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);

            Mechanic mechanic = null;
            if (itemReq.getMechanicId() != null) {
                mechanic = mechanicRepository.findActiveById(itemReq.getMechanicId())
                        .orElseThrow(() -> new BadRequestException("Selected mechanic is not available."));
            }

            if (!isService) {
                Inventory inv = inventoryRepository.findByProductProductId(product.getProductId())
                        .orElseThrow(() -> new BadRequestException("No inventory record for " + product.getProductName()));
                int currentQty = inv.getQuantity() == null ? 0 : inv.getQuantity();
                int currentActual = inv.getActual() == null ? currentQty : inv.getActual();
                if (currentQty < qty) {
                    throw new BadRequestException(
                            "Insufficient stock for " + product.getProductName() + " (available: " + currentQty + ")."
                    );
                }
                int nextQty = currentQty - qty;
                int nextActual = Math.max(0, currentActual - qty);
                inv.setQuantity(nextQty);
                inv.setExpected(nextQty);
                inv.setActual(nextActual);
                inventoryRepository.save(inv);

                notificationService.notifyLowStockIfCrossed(
                        product.getProductName(),
                        currentQty,
                        nextQty,
                        inv.getReorderLevel() == null ? 0 : inv.getReorderLevel());

                stockEvents.add(InventoryStockEvent.builder()
                        .inventory(inv)
                        .eventType("SALE")
                        .quantityBefore(currentQty)
                        .quantityAfter(nextQty)
                        .actualBefore(currentActual)
                        .actualAfter(nextActual)
                        .referenceType("SALE")
                        .reason("POS Sale")
                        .createdBy(cashier)
                        .build());
            }

            BigDecimal lineTotal = unitPrice.multiply(BigDecimal.valueOf(qty)).setScale(2, RoundingMode.HALF_UP);
            subtotal = subtotal.add(lineTotal);

            SoldItem soldItem = SoldItem.builder()
                    .sale(sale)
                    .product(product)
                    .mechanic(mechanic)
                    .quantity(qty)
                    .unitPrice(unitPrice)
                    .mechanicPayoutStatus(mechanic != null ? "Unpaid" : null)
                    .build();
            sale.getItems().add(soldItem);

            receiptItems.add(PosCheckoutResponse.ReceiptItem.builder()
                    .productName(product.getProductName())
                    .sku(product.getSku())
                    .quantity(qty)
                    .unitPrice(unitPrice)
                    .lineTotal(lineTotal)
                    .mechanicName(mechanic != null ? mechanic.getFullName() : null)
                    .build());
        }

        BigDecimal taxRate = request.getTaxRate() == null ? DEFAULT_TAX_RATE : request.getTaxRate();
        BigDecimal taxAmount = subtotal.multiply(taxRate).divide(HUNDRED, 2, RoundingMode.HALF_UP);
        BigDecimal grandTotal = subtotal.add(taxAmount).setScale(2, RoundingMode.HALF_UP);

        BigDecimal amountTendered = request.getAmountTendered().setScale(2, RoundingMode.HALF_UP);
        if ("Cash".equalsIgnoreCase(paymentMethod) && amountTendered.compareTo(grandTotal) < 0) {
            throw new BadRequestException("Amount tendered is less than the grand total.");
        }
        if (!"Cash".equalsIgnoreCase(paymentMethod)) {
            amountTendered = grandTotal;
        }
        BigDecimal changeAmount = amountTendered.subtract(grandTotal).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);

        sale.setTaxAmount(taxAmount);

        Payment payment = Payment.builder()
                .sale(sale)
                .amountPaid(grandTotal)
                .cashReceived("Cash".equalsIgnoreCase(paymentMethod) ? amountTendered : null)
                .paymentMethod(paymentMethod)
                .paymentStatus("Paid")
                .build();
        sale.getPayments().add(payment);

        Sale savedSale = saleRepository.save(sale);

        // Save stock events with invoice reference
        String invoiceCode = String.format("INV-%06d", savedSale.getInvoiceId());
        for (InventoryStockEvent event : stockEvents) {
            event.setReferenceId(invoiceCode);
        }
        if (!stockEvents.isEmpty()) {
            stockEventRepository.saveAll(stockEvents);
        }

        // Update active shift cashSales when payment is Cash
        if ("Cash".equalsIgnoreCase(paymentMethod)) {
            posShiftService.addCashSales(activeShift, grandTotal);
        }

        auditRecorder.record(cashier, "CREATE", "Sale", savedSale.getInvoiceId(),
                "Completed POS sale " + invoiceCode + " (" + paymentMethod + ", ₱" + grandTotal + ")");

        return PosCheckoutResponse.builder()
                .invoiceId(savedSale.getInvoiceId())
                .invoiceCode(invoiceCode)
                .createdAt(savedSale.getCreatedAt())
                .customerName(customer.getFullName())
                .cashierName(cashier.getFullName())
                .paymentMethod(paymentMethod)
                .subtotal(subtotal.setScale(2, RoundingMode.HALF_UP))
                .taxAmount(taxAmount)
                .totalAmount(grandTotal)
                .amountTendered(amountTendered)
                .changeAmount(changeAmount)
                .items(receiptItems)
                .build();
    }

    private String normalizePaymentMethod(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return "Cash";
        }
        String trimmed = raw.trim();
        if ("Cash".equalsIgnoreCase(trimmed)) return "Cash";
        if ("GCash".equalsIgnoreCase(trimmed)) return "GCash";
        if ("PayMaya".equalsIgnoreCase(trimmed) || "Maya".equalsIgnoreCase(trimmed)) return "PayMaya";
        throw new BadRequestException("Unsupported payment method: " + trimmed);
    }

    private User resolveUser(String username) {
        if (username == null || username.isBlank()) {
            return null;
        }
        return userRepository.findActiveByUsernameIgnoreCase(username).orElse(null);
    }
}
