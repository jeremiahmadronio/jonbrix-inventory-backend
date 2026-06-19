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
import com.jonbrix.inventory.sales.dto.CashierShiftRowResponse;
import com.jonbrix.inventory.sales.dto.CloseShiftRequest;
import com.jonbrix.inventory.sales.dto.PosCatalogItemResponse;
import com.jonbrix.inventory.sales.dto.PosCheckoutRequest;
import com.jonbrix.inventory.sales.dto.PosCheckoutResponse;
import com.jonbrix.inventory.sales.dto.StartShiftRequest;
import com.jonbrix.inventory.sales.model.CashDrawerShift;
import com.jonbrix.inventory.sales.model.Customer;
import com.jonbrix.inventory.sales.model.Payment;
import com.jonbrix.inventory.sales.model.PosTerminal;
import com.jonbrix.inventory.sales.model.Sale;
import com.jonbrix.inventory.sales.model.SoldItem;
import com.jonbrix.inventory.sales.repository.CashDrawerShiftRepository;
import com.jonbrix.inventory.sales.repository.CustomerRepository;
import com.jonbrix.inventory.sales.repository.PosTerminalRepository;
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
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class PosService {

    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private static final BigDecimal DEFAULT_TAX_RATE = new BigDecimal("3");

    private final ProductRepository productRepository;
    private final InventoryRepository inventoryRepository;
    private final InventoryStockEventRepository stockEventRepository;
    private final MechanicRepository mechanicRepository;
    private final CashDrawerShiftRepository shiftRepository;
    private final SaleRepository saleRepository;
    private final CustomerRepository customerRepository;
    private final PosTerminalRepository terminalRepository;
    private final UserRepository userRepository;
    private final AuditLogRepository auditLogRepository;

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

    @Transactional(readOnly = true)
    public CashierShiftRowResponse getActiveShift(String username) {
        User user = resolveUser(username);
        if (user == null) {
            return null;
        }
        return shiftRepository
                .findFirstByUserUserIdAndStatusOrderByOpenedAtDesc(user.getUserId(), "Open")
                .map(this::toShiftRow)
                .orElse(null);
    }

    @Transactional
    public CashierShiftRowResponse startShift(StartShiftRequest request, String username) {
        User user = resolveUser(username);
        if (user == null) {
            throw new BadRequestException("Authenticated user not found.");
        }

        boolean hasOpen = shiftRepository
                .findFirstByUserUserIdAndStatusOrderByOpenedAtDesc(user.getUserId(), "Open")
                .isPresent();
        if (hasOpen) {
            throw new BadRequestException("You already have an active open shift.");
        }

        PosTerminal terminal = terminalRepository.findFirstByStatusOrderByTerminalIdAsc("Active").orElse(null);
        BigDecimal startingCash = request.getStartingCash().setScale(2, RoundingMode.HALF_UP);
        String notes = request.getShiftNotes() == null ? null : request.getShiftNotes().trim();

        CashDrawerShift shift = CashDrawerShift.builder()
                .user(user)
                .posTerminal(terminal)
                .startingCash(startingCash)
                .cashSales(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP))
                .shiftNotes(notes != null && !notes.isEmpty() ? notes : null)
                .status("Open")
                .build();

        CashDrawerShift saved = shiftRepository.save(shift);
        recordAudit(user, "CREATE", "CashDrawerShift",
                "Started POS shift with starting cash ₱" + startingCash);

        return toShiftRow(saved);
    }

    @Transactional
    public CashierShiftRowResponse closeShift(Long shiftId, CloseShiftRequest request, String username) {
        User user = resolveUser(username);
        CashDrawerShift shift = shiftRepository.findById(shiftId)
                .orElseThrow(() -> new ResourceNotFoundException("Cash drawer shift not found."));

        if (!"Open".equalsIgnoreCase(shift.getStatus())) {
            throw new BadRequestException("This shift is already closed.");
        }

        BigDecimal actualCount = request.getActualCount().setScale(2, RoundingMode.HALF_UP);
        shift.setActualCount(actualCount);
        if (request.getShiftNotes() != null && !request.getShiftNotes().trim().isEmpty()) {
            shift.setShiftNotes(request.getShiftNotes().trim());
        }
        shift.setStatus("Closed");
        shift.setClosedAt(OffsetDateTime.now());

        CashDrawerShift saved = shiftRepository.save(shift);
        recordAudit(user, "UPDATE", "CashDrawerShift",
                "Closed POS shift #" + saved.getShiftId() + " with actual cash count ₱" + actualCount);

        return toShiftRow(saved);
    }

    @Transactional
    public PosCheckoutResponse checkout(PosCheckoutRequest request, String username) {
        User cashier = resolveUser(username);
        if (cashier == null) {
            throw new BadRequestException("Authenticated cashier not found.");
        }

        CashDrawerShift activeShift = shiftRepository
                .findFirstByUserUserIdAndStatusOrderByOpenedAtDesc(cashier.getUserId(), "Open")
                .orElseThrow(() -> new BadRequestException("Please start your shift before processing sales."));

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
            BigDecimal prevCash = activeShift.getCashSales() == null ? BigDecimal.ZERO : activeShift.getCashSales();
            activeShift.setCashSales(prevCash.add(grandTotal).setScale(2, RoundingMode.HALF_UP));
            shiftRepository.save(activeShift);
        }

        recordAudit(cashier, "CREATE", "Sale",
                "Completed POS sale " + invoiceCode + " (" + paymentMethod + ", ₱" + grandTotal + ")");

        return PosCheckoutResponse.builder()
                .invoiceId(savedSale.getInvoiceId())
                .invoiceCode(invoiceCode)
                .createdAt(savedSale.getCreatedAt())
                .customerName(customer != null ? customer.getFullName() : "Walk-in Customer")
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

    private CashierShiftRowResponse toShiftRow(CashDrawerShift shift) {
        BigDecimal starting = shift.getStartingCash() == null ? BigDecimal.ZERO : shift.getStartingCash();
        BigDecimal cashSales = shift.getCashSales() == null ? BigDecimal.ZERO : shift.getCashSales();
        BigDecimal expected = starting.add(cashSales);

        return CashierShiftRowResponse.builder()
                .shiftId(shift.getShiftId())
                .cashierName(shift.getUser() != null ? shift.getUser().getFullName() : "Cashier")
                .startingCash(starting.setScale(2, RoundingMode.HALF_UP))
                .cashSales(cashSales.setScale(2, RoundingMode.HALF_UP))
                .totalExpected(expected.setScale(2, RoundingMode.HALF_UP))
                .actualCount(shift.getActualCount() != null
                        ? shift.getActualCount().setScale(2, RoundingMode.HALF_UP)
                        : null)
                .shiftNotes(shift.getShiftNotes())
                .status(shift.getStatus())
                .openedAt(shift.getOpenedAt())
                .closedAt(shift.getClosedAt())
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

    private void recordAudit(User actor, String action, String entityType, String details) {
        auditLogRepository.save(AuditLog.builder()
                .user(actor)
                .action(action)
                .entityType(entityType)
                .details(details)
                .build());
    }
}
