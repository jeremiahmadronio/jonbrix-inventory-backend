package com.jonbrix.inventory.sales.service;

import com.jonbrix.inventory.catalog.model.Product;
import com.jonbrix.inventory.sales.dto.CashierShiftRowResponse;
import com.jonbrix.inventory.sales.dto.CashierShiftSummaryResponse;
import com.jonbrix.inventory.sales.dto.SaleDetailsResponse;
import com.jonbrix.inventory.sales.dto.SaleRowResponse;
import com.jonbrix.inventory.sales.dto.SalesPerformancePointResponse;
import com.jonbrix.inventory.sales.dto.SalesSummaryResponse;
import com.jonbrix.inventory.sales.model.CashDrawerShift;
import com.jonbrix.inventory.sales.model.Payment;
import com.jonbrix.inventory.sales.model.Sale;
import com.jonbrix.inventory.sales.model.SoldItem;
import com.jonbrix.inventory.sales.repository.CashDrawerShiftRepository;
import com.jonbrix.inventory.sales.repository.SaleRepository;
import com.jonbrix.inventory.shared.dto.PagedResponse;
import com.jonbrix.inventory.shared.exception.ResourceNotFoundException;
import com.jonbrix.inventory.shared.settings.model.SystemSetting;
import com.jonbrix.inventory.shared.settings.repository.SystemSettingRepository;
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
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class SalesManagementService {

    private static final String COMMISSION_RATE_KEY = "mechanic_commission_rate";
    private static final int DEFAULT_MECHANIC_SHARE_PERCENT = 80;
    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private static final DateTimeFormatter MONTH_LABEL_FMT = DateTimeFormatter.ofPattern("MMM yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter DAY_LABEL_FMT = DateTimeFormatter.ofPattern("MMM dd", Locale.ENGLISH);

    private final SaleRepository saleRepository;
    private final CashDrawerShiftRepository shiftRepository;
    private final SystemSettingRepository systemSettingRepository;

    @Transactional(readOnly = true)
    public SalesSummaryResponse getSalesSummary() {
        List<Sale> nonVoidedSales = saleRepository.findAllNonVoidedWithItems();
        int storeSharePercent = 100 - resolveMechanicSharePercent();

        BigDecimal totalRevenue = BigDecimal.ZERO;
        BigDecimal totalProfit = BigDecimal.ZERO;
        long completedSales = 0;
        long refundedSales = 0;

        for (Sale sale : nonVoidedSales) {
            String status = sale.getStatus() == null ? "" : sale.getStatus();
            if ("Refunded".equalsIgnoreCase(status)) {
                refundedSales++;
                continue;
            }
            if ("Completed".equalsIgnoreCase(status)) {
                completedSales++;
            }

            BigDecimal saleSubtotal = BigDecimal.ZERO;
            for (SoldItem item : sale.getItems()) {
                BigDecimal lineTotal = item.getUnitPrice().multiply(BigDecimal.valueOf(item.getQuantity()));
                saleSubtotal = saleSubtotal.add(lineTotal);

                Product product = item.getProduct();
                boolean isServiceJob = item.getMechanic() != null
                        || (product != null && Boolean.TRUE.equals(product.getIsService()));
                if (isServiceJob) {
                    BigDecimal storeCut = lineTotal
                            .multiply(BigDecimal.valueOf(storeSharePercent))
                            .divide(HUNDRED, 2, RoundingMode.HALF_UP);
                    totalProfit = totalProfit.add(storeCut);
                } else {
                    BigDecimal unitCost = product != null && product.getUnitPrice() != null
                            ? product.getUnitPrice()
                            : BigDecimal.ZERO;
                    BigDecimal itemProfit = item.getUnitPrice().subtract(unitCost)
                            .multiply(BigDecimal.valueOf(item.getQuantity()));
                    totalProfit = totalProfit.add(itemProfit);
                }
            }

            BigDecimal tax = sale.getTaxAmount() == null ? BigDecimal.ZERO : sale.getTaxAmount();
            BigDecimal serviceCharge = sale.getServiceCharge() == null ? BigDecimal.ZERO : sale.getServiceCharge();
            totalRevenue = totalRevenue.add(saleSubtotal).add(tax).add(serviceCharge);
        }

        long totalTransactions = saleRepository.count();

        return SalesSummaryResponse.builder()
                .totalRevenue(totalRevenue.setScale(2, RoundingMode.HALF_UP))
                .totalTransactions(totalTransactions)
                .totalProfit(totalProfit.setScale(2, RoundingMode.HALF_UP))
                .completedSales(completedSales)
                .refundedSales(refundedSales)
                .build();
    }

    @Transactional(readOnly = true)
    public List<SalesPerformancePointResponse> getSalesPerformance(String range) {
        String normalized = range == null ? "semiannual" : range.trim().toLowerCase(Locale.ENGLISH);
        List<Sale> sales = saleRepository.findAllNonVoidedWithItems();
        LocalDate today = LocalDate.now();

        if ("month".equals(normalized)) {
            YearMonth currentMonth = YearMonth.from(today);
            int daysInMonth = currentMonth.lengthOfMonth();
            Map<LocalDate, BigDecimal> revByDay = new LinkedHashMap<>();
            Map<LocalDate, Long> txByDay = new LinkedHashMap<>();
            for (int day = 1; day <= daysInMonth; day++) {
                LocalDate date = currentMonth.atDay(day);
                revByDay.put(date, BigDecimal.ZERO);
                txByDay.put(date, 0L);
            }

            for (Sale sale : sales) {
                if ("Refunded".equalsIgnoreCase(sale.getStatus())) continue;
                LocalDate d = sale.getInvoiceDate();
                if (d != null && revByDay.containsKey(d)) {
                    revByDay.put(d, revByDay.get(d).add(computeSaleTotal(sale)));
                    txByDay.put(d, txByDay.get(d) + 1);
                }
            }

            List<SalesPerformancePointResponse> points = new ArrayList<>();
            for (Map.Entry<LocalDate, BigDecimal> entry : revByDay.entrySet()) {
                points.add(SalesPerformancePointResponse.builder()
                        .label(entry.getKey().format(DAY_LABEL_FMT))
                        .revenue(entry.getValue().setScale(2, RoundingMode.HALF_UP))
                        .transactions(txByDay.get(entry.getKey()))
                        .build());
            }
            return points;
        }

        int monthsCount = "annual".equals(normalized) ? 12 : 6;
        YearMonth endMonth = YearMonth.from(today);
        YearMonth startMonth = endMonth.minusMonths(monthsCount - 1L);

        Map<YearMonth, BigDecimal> revByMonth = new LinkedHashMap<>();
        Map<YearMonth, Long> txByMonth = new LinkedHashMap<>();
        for (int i = 0; i < monthsCount; i++) {
            YearMonth ym = startMonth.plusMonths(i);
            revByMonth.put(ym, BigDecimal.ZERO);
            txByMonth.put(ym, 0L);
        }

        for (Sale sale : sales) {
            if ("Refunded".equalsIgnoreCase(sale.getStatus())) continue;
            LocalDate d = sale.getInvoiceDate();
            if (d == null) continue;
            YearMonth ym = YearMonth.from(d);
            if (revByMonth.containsKey(ym)) {
                revByMonth.put(ym, revByMonth.get(ym).add(computeSaleTotal(sale)));
                txByMonth.put(ym, txByMonth.get(ym) + 1);
            }
        }

        List<SalesPerformancePointResponse> points = new ArrayList<>();
        for (Map.Entry<YearMonth, BigDecimal> entry : revByMonth.entrySet()) {
            points.add(SalesPerformancePointResponse.builder()
                    .label(entry.getKey().format(MONTH_LABEL_FMT))
                    .revenue(entry.getValue().setScale(2, RoundingMode.HALF_UP))
                    .transactions(txByMonth.get(entry.getKey()))
                    .build());
        }
        return points;
    }

    @Transactional(readOnly = true)
    public PagedResponse<SaleRowResponse> listSales(
            int page,
            int size,
            String status,
            LocalDate fromDate,
            LocalDate toDate,
            String search
    ) {
        int safePage = Math.max(1, page);
        int safeSize = Math.min(Math.max(1, size), 100);
        String trimmedStatus = status == null ? "" : status.trim();
        String query = search == null ? "" : search.trim().toLowerCase(Locale.ENGLISH);

        Specification<Sale> spec = (root, cq, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (!trimmedStatus.isEmpty() && !"ALL".equalsIgnoreCase(trimmedStatus)) {
                predicates.add(cb.equal(cb.lower(root.get("status")), trimmedStatus.toLowerCase(Locale.ENGLISH)));
            }
            if (fromDate != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("invoiceDate"), fromDate));
            }
            if (toDate != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("invoiceDate"), toDate));
            }
            if (!query.isEmpty()) {
                Long parsedId = parseInvoiceIdQuery(query);
                if (parsedId != null) {
                    predicates.add(cb.equal(root.get("invoiceId"), parsedId));
                } else {
                    predicates.add(cb.like(cb.lower(root.get("status")), "%" + query + "%"));
                }
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        PageRequest pageable = PageRequest.of(
                safePage - 1,
                safeSize,
                Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("invoiceId"))
        );

        Page<Sale> result = saleRepository.findAll(spec, pageable);
        List<SaleRowResponse> rows = result.getContent().stream().map(this::toSaleRow).toList();

        return PagedResponse.<SaleRowResponse>builder()
                .items(rows)
                .page(safePage)
                .size(safeSize)
                .totalItems(result.getTotalElements())
                .totalPages(Math.max(1, result.getTotalPages()))
                .build();
    }

    @Transactional(readOnly = true)
    public SaleDetailsResponse getSaleDetails(Long invoiceId) {
        Sale sale = saleRepository.findByIdWithDetails(invoiceId)
                .orElseThrow(() -> new ResourceNotFoundException("Sales invoice not found."));

        BigDecimal subtotal = BigDecimal.ZERO;
        List<SaleDetailsResponse.ItemDto> itemDtos = new ArrayList<>();
        for (SoldItem item : sale.getItems()) {
            BigDecimal lineTotal = item.getUnitPrice()
                    .multiply(BigDecimal.valueOf(item.getQuantity()))
                    .setScale(2, RoundingMode.HALF_UP);
            subtotal = subtotal.add(lineTotal);

            Product product = item.getProduct();
            itemDtos.add(SaleDetailsResponse.ItemDto.builder()
                    .soldItemId(item.getSoldItemId())
                    .productId(product != null ? product.getProductId() : null)
                    .sku(product != null ? product.getSku() : "")
                    .productName(product != null ? product.getProductName() : "Unknown Item")
                    .isService(product != null && Boolean.TRUE.equals(product.getIsService()))
                    .mechanicName(item.getMechanic() != null ? item.getMechanic().getFullName() : null)
                    .quantity(item.getQuantity())
                    .unitPrice(item.getUnitPrice().setScale(2, RoundingMode.HALF_UP))
                    .lineTotal(lineTotal)
                    .build());
        }

        List<SaleDetailsResponse.PaymentDto> paymentDtos = sale.getPayments().stream()
                .map(p -> SaleDetailsResponse.PaymentDto.builder()
                        .paymentId(p.getPaymentId())
                        .paymentMethod(p.getPaymentMethod())
                        .paymentStatus(p.getPaymentStatus())
                        .amountPaid(p.getAmountPaid().setScale(2, RoundingMode.HALF_UP))
                        .cashReceived(p.getCashReceived() != null
                                ? p.getCashReceived().setScale(2, RoundingMode.HALF_UP)
                                : null)
                        .paidAt(p.getPaidAt())
                        .build())
                .toList();

        BigDecimal tax = sale.getTaxAmount() == null ? BigDecimal.ZERO : sale.getTaxAmount();
        BigDecimal serviceCharge = sale.getServiceCharge() == null ? BigDecimal.ZERO : sale.getServiceCharge();
        BigDecimal totalAmount = subtotal.add(tax).add(serviceCharge).setScale(2, RoundingMode.HALF_UP);

        return SaleDetailsResponse.builder()
                .invoiceId(sale.getInvoiceId())
                .invoiceCode(formatInvoiceCode(sale.getInvoiceId()))
                .invoiceDate(sale.getInvoiceDate())
                .createdAt(sale.getCreatedAt())
                .status(sale.getStatus())
                .cashierName(sale.getUser() != null ? sale.getUser().getFullName() : "System")
                .customerName(sale.getCustomer() != null ? sale.getCustomer().getFullName() : "Walk-in Customer")
                .terminalName(sale.getPosTerminal() != null ? sale.getPosTerminal().getTerminalName() : "Main POS")
                .subtotal(subtotal.setScale(2, RoundingMode.HALF_UP))
                .taxAmount(tax.setScale(2, RoundingMode.HALF_UP))
                .serviceCharge(serviceCharge.setScale(2, RoundingMode.HALF_UP))
                .totalAmount(totalAmount)
                .voidReason(sale.getVoidReason())
                .voidedAt(sale.getVoidedAt())
                .items(itemDtos)
                .payments(paymentDtos)
                .build();
    }

    @Transactional(readOnly = true)
    public CashierShiftSummaryResponse getCashierShiftSummary() {
        BigDecimal starting = shiftRepository.sumTotalStartingCash();
        BigDecimal cashSales = shiftRepository.sumTotalCashSales();
        if (starting == null) starting = BigDecimal.ZERO;
        if (cashSales == null) cashSales = BigDecimal.ZERO;
        BigDecimal expected = starting.add(cashSales);

        return CashierShiftSummaryResponse.builder()
                .totalStartingCash(starting.setScale(2, RoundingMode.HALF_UP))
                .totalCashSales(cashSales.setScale(2, RoundingMode.HALF_UP))
                .totalExpectedCash(expected.setScale(2, RoundingMode.HALF_UP))
                .build();
    }

    @Transactional(readOnly = true)
    public PagedResponse<CashierShiftRowResponse> listCashierShifts(
            int page,
            int size,
            String status,
            LocalDate fromDate,
            LocalDate toDate
    ) {
        int safePage = Math.max(1, page);
        int safeSize = Math.min(Math.max(1, size), 100);
        String trimmedStatus = status == null ? "" : status.trim();

        Specification<CashDrawerShift> spec = (root, cq, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (!trimmedStatus.isEmpty() && !"ALL".equalsIgnoreCase(trimmedStatus)) {
                predicates.add(cb.equal(cb.lower(root.get("status")), trimmedStatus.toLowerCase(Locale.ENGLISH)));
            }
            if (fromDate != null) {
                OffsetDateTime startOfDay = fromDate.atStartOfDay().atOffset(ZoneOffset.ofHours(8));
                predicates.add(cb.greaterThanOrEqualTo(root.get("openedAt"), startOfDay));
            }
            if (toDate != null) {
                OffsetDateTime endOfDay = toDate.plusDays(1).atStartOfDay().atOffset(ZoneOffset.ofHours(8));
                predicates.add(cb.lessThan(root.get("openedAt"), endOfDay));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        PageRequest pageable = PageRequest.of(
                safePage - 1,
                safeSize,
                Sort.by(Sort.Order.desc("openedAt"))
        );

        Page<CashDrawerShift> result = shiftRepository.findAll(spec, pageable);
        List<CashierShiftRowResponse> rows = result.getContent().stream().map(this::toShiftRow).toList();

        return PagedResponse.<CashierShiftRowResponse>builder()
                .items(rows)
                .page(safePage)
                .size(safeSize)
                .totalItems(result.getTotalElements())
                .totalPages(Math.max(1, result.getTotalPages()))
                .build();
    }

    private SaleRowResponse toSaleRow(Sale sale) {
        int totalItems = sale.getItems().stream()
                .mapToInt(item -> item.getQuantity() == null ? 0 : item.getQuantity())
                .sum();
        String paymentMethod = sale.getPayments().isEmpty()
                ? "Cash"
                : sale.getPayments().stream()
                .map(Payment::getPaymentMethod)
                .distinct()
                .reduce((a, b) -> a + ", " + b)
                .orElse("Cash");

        return SaleRowResponse.builder()
                .invoiceId(sale.getInvoiceId())
                .invoiceCode(formatInvoiceCode(sale.getInvoiceId()))
                .invoiceDate(sale.getInvoiceDate())
                .createdAt(sale.getCreatedAt())
                .cashierName(sale.getUser() != null ? sale.getUser().getFullName() : "System")
                .customerName(sale.getCustomer() != null ? sale.getCustomer().getFullName() : "Walk-in Customer")
                .totalItems(totalItems)
                .paymentMethod(paymentMethod)
                .totalAmount(computeSaleTotal(sale))
                .status(sale.getStatus())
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

    private BigDecimal computeSaleTotal(Sale sale) {
        BigDecimal subtotal = BigDecimal.ZERO;
        for (SoldItem item : sale.getItems()) {
            subtotal = subtotal.add(item.getUnitPrice().multiply(BigDecimal.valueOf(item.getQuantity())));
        }
        BigDecimal tax = sale.getTaxAmount() == null ? BigDecimal.ZERO : sale.getTaxAmount();
        BigDecimal serviceCharge = sale.getServiceCharge() == null ? BigDecimal.ZERO : sale.getServiceCharge();
        return subtotal.add(tax).add(serviceCharge).setScale(2, RoundingMode.HALF_UP);
    }

    private int resolveMechanicSharePercent() {
        return systemSettingRepository.findById(COMMISSION_RATE_KEY)
                .map(SystemSetting::getSettingValue)
                .map(val -> {
                    try {
                        int parsed = Integer.parseInt(val.trim());
                        return Math.min(100, Math.max(0, parsed));
                    } catch (NumberFormatException ex) {
                        return DEFAULT_MECHANIC_SHARE_PERCENT;
                    }
                })
                .orElse(DEFAULT_MECHANIC_SHARE_PERCENT);
    }

    private String formatInvoiceCode(Long invoiceId) {
        return String.format("INV-%06d", invoiceId == null ? 0L : invoiceId);
    }

    private Long parseInvoiceIdQuery(String query) {
        String digits = query.replace("inv-", "").replace("inv", "").replace("#", "").trim();
        if (digits.matches("\\d+")) {
            try {
                return Long.parseLong(digits);
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }
}
