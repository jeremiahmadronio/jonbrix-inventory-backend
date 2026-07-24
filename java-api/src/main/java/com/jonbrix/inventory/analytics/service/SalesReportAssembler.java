package com.jonbrix.inventory.analytics.service;

import com.jonbrix.inventory.analytics.dto.ReportsOverviewResponse;
import com.jonbrix.inventory.catalog.model.Product;
import com.jonbrix.inventory.mechanics.model.Mechanic;
import com.jonbrix.inventory.mechanics.repository.MechanicRepository;
import com.jonbrix.inventory.sales.model.Payment;
import com.jonbrix.inventory.sales.model.Sale;
import com.jonbrix.inventory.sales.model.SoldItem;
import com.jonbrix.inventory.sales.repository.SaleRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Builds the sales side of the reports overview: revenue KPIs, the daily trend,
 * category and payment breakdowns, top products/services, and mechanic
 * commissions — all derived from completed (non-voided) sales in the date range.
 */
@Component
@RequiredArgsConstructor
class   SalesReportAssembler {

    private final SaleRepository saleRepository;
    private final MechanicRepository mechanicRepository;

    /** The sales-derived figures consumed by the reports overview. */
    record Section(
            BigDecimal grossRevenue,
            long completedInvoices,
            BigDecimal estimatedProfit,
            BigDecimal serviceRevenue,
            long serviceJobsCount,
            List<ReportsOverviewResponse.DailyTrendPoint> dailySalesTrend,
            List<ReportsOverviewResponse.BreakdownItem> categoryRevenueShare,
            List<ReportsOverviewResponse.PaymentBreakdownItem> paymentMethodBreakdown,
            List<ReportsOverviewResponse.RankedItem> topSellingProducts,
            List<ReportsOverviewResponse.RankedItem> topRequestedServices,
            List<ReportsOverviewResponse.MechanicCommissionItem> mechanicCommissions,
            List<ReportsOverviewResponse.ServiceMechanicRow> serviceRows,
            List<ReportsOverviewResponse.SalesRow> salesRows
    ) {
    }

    Section assemble(LocalDate fromDate, LocalDate toDate, BigDecimal mechanicRate, BigDecimal storeRate) {
        // Load active (non-voided) sales filtered by date range
        List<Sale> allSales = saleRepository.findAllNonVoidedWithItems().stream()
                .filter(s -> ReportSupport.isWithinDateRange(s.getInvoiceDate(), fromDate, toDate))
                .sorted(Comparator.comparing(Sale::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();

        BigDecimal grossRevenue = BigDecimal.ZERO;
        BigDecimal estimatedProfit = BigDecimal.ZERO;
        BigDecimal serviceRevenue = BigDecimal.ZERO;
        long completedInvoices = 0;
        long serviceJobsCount = 0;

        // Daily trend map (ordered by date)
        Map<LocalDate, BigDecimal> dailyRevenueMap = new TreeMap<>();
        Map<LocalDate, Long> dailyTxnMap = new TreeMap<>();

        // Category revenue share (for non-service products)
        Map<String, BigDecimal> categoryRevenueMap = new LinkedHashMap<>();

        // Payment method breakdown
        Map<String, BigDecimal> paymentAmountMap = new LinkedHashMap<>();
        Map<String, Long> paymentCountMap = new LinkedHashMap<>();

        // Top selling items (products & services)
        Map<String, ItemAggregate> topItemsMap = new LinkedHashMap<>();

        // Top requested services
        Map<String, ItemAggregate> topServicesMap = new LinkedHashMap<>();

        // Mechanic aggregates (only active non-deleted, non-purged, non-archived mechanics)
        List<Mechanic> activeMechanics = mechanicRepository.findAllNonArchived().stream()
                .filter(m -> m.getDeletedAt() == null
                        && m.getPurgedAt() == null
                        && !"Deleted".equalsIgnoreCase(m.getStatus())
                        && !"Archived".equalsIgnoreCase(m.getStatus()))
                .sorted(Comparator.comparing(Mechanic::getFullName, String.CASE_INSENSITIVE_ORDER))
                .toList();

        Map<Long, MechanicAggregate> mechanicAggMap = new LinkedHashMap<>();
        for (Mechanic m : activeMechanics) {
            mechanicAggMap.put(m.getMechanicId(), new MechanicAggregate(m.getFullName()));
        }

        List<ReportsOverviewResponse.SalesRow> salesRows = new ArrayList<>();

        for (Sale sale : allSales) {
            boolean isCompleted = "Completed".equalsIgnoreCase(sale.getStatus());
            int totalQty = 0;
            BigDecimal saleSubtotal = BigDecimal.ZERO;

            for (SoldItem item : sale.getItems()) {
                int qty = item.getQuantity() != null ? item.getQuantity() : 0;
                BigDecimal unitPrice = item.getUnitPrice() != null ? item.getUnitPrice() : BigDecimal.ZERO;
                BigDecimal lineTotal = unitPrice.multiply(BigDecimal.valueOf(qty));
                totalQty += qty;
                saleSubtotal = saleSubtotal.add(lineTotal);

                if (!isCompleted) {
                    continue;
                }

                Product product = item.getProduct();
                boolean isService = product != null && Boolean.TRUE.equals(product.getIsService());
                String itemName = product != null ? product.getProductName() : "Unknown Item";
                String unitLabel = product != null && product.getUnitOfMeasurement() != null
                        ? product.getUnitOfMeasurement()
                        : "units";

                ItemAggregate topAgg = topItemsMap.computeIfAbsent(
                        itemName,
                        k -> new ItemAggregate(k, isService ? "jobs completed" : unitLabel.toLowerCase(Locale.ENGLISH) + " sold")
                );
                topAgg.revenue = topAgg.revenue.add(lineTotal);
                topAgg.count += qty;

                if (isService) {
                    serviceRevenue = serviceRevenue.add(lineTotal);
                    serviceJobsCount += qty;
                    estimatedProfit = estimatedProfit.add(lineTotal.multiply(storeRate));

                    ItemAggregate srvAgg = topServicesMap.computeIfAbsent(
                            itemName,
                            k -> new ItemAggregate(k, "jobs completed")
                    );
                    srvAgg.revenue = srvAgg.revenue.add(lineTotal);
                    srvAgg.count += qty;

                    Mechanic mech = item.getMechanic();
                    if (mech != null && mechanicAggMap.containsKey(mech.getMechanicId())) {
                        MechanicAggregate ma = mechanicAggMap.get(mech.getMechanicId());
                        ma.jobs += qty;
                        ma.grossFee = ma.grossFee.add(lineTotal);
                        ma.serviceCounts.merge(itemName, (long) qty, Long::sum);
                    }
                } else {
                    BigDecimal cost = product != null && product.getUnitPrice() != null
                            ? product.getUnitPrice()
                            : BigDecimal.ZERO;
                    BigDecimal margin = unitPrice.subtract(cost).multiply(BigDecimal.valueOf(qty));
                    estimatedProfit = estimatedProfit.add(margin);

                    String catName = product != null && product.getCategory() != null
                            ? product.getCategory().getCategoryName()
                            : "Uncategorized";
                    categoryRevenueMap.merge(catName, lineTotal, BigDecimal::add);
                }
            }

            BigDecimal saleTotal = saleSubtotal
                    .add(sale.getTaxAmount() != null ? sale.getTaxAmount() : BigDecimal.ZERO)
                    .add(sale.getServiceCharge() != null ? sale.getServiceCharge() : BigDecimal.ZERO)
                    .setScale(2, RoundingMode.HALF_UP);

            String paymentMethod = resolvePaymentMethod(sale);

            if (isCompleted) {
                completedInvoices++;
                grossRevenue = grossRevenue.add(saleTotal);
                LocalDate invDate = sale.getInvoiceDate() != null
                        ? sale.getInvoiceDate()
                        : LocalDate.now(ReportSupport.MANILA_ZONE);
                dailyRevenueMap.merge(invDate, saleTotal, BigDecimal::add);
                dailyTxnMap.merge(invDate, 1L, Long::sum);

                paymentAmountMap.merge(paymentMethod, saleTotal, BigDecimal::add);
                paymentCountMap.merge(paymentMethod, 1L, Long::sum);
            }

            salesRows.add(ReportsOverviewResponse.SalesRow.builder()
                    .invoice(String.format("INV-%06d", sale.getInvoiceId()))
                    .date(ReportSupport.formatDate(sale.getInvoiceDate()))
                    .cashier(sale.getUser() != null ? sale.getUser().getFullName() : "System")
                    .payment(paymentMethod)
                    .items(totalQty)
                    .total(saleTotal)
                    .status(sale.getStatus())
                    .build());
        }

        // Daily Sales Trend
        List<ReportsOverviewResponse.DailyTrendPoint> dailySalesTrend = new ArrayList<>();
        for (Map.Entry<LocalDate, BigDecimal> entry : dailyRevenueMap.entrySet()) {
            dailySalesTrend.add(ReportsOverviewResponse.DailyTrendPoint.builder()
                    .label(entry.getKey().format(ReportSupport.CHART_DAY_FMT))
                    .revenue(entry.getValue().setScale(2, RoundingMode.HALF_UP))
                    .transactions(dailyTxnMap.getOrDefault(entry.getKey(), 0L))
                    .build());
        }

        // Category Revenue Share
        BigDecimal totalCategoryRev = categoryRevenueMap.values().stream()
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        List<ReportsOverviewResponse.BreakdownItem> categoryRevenueShare = categoryRevenueMap.entrySet().stream()
                .sorted(Map.Entry.<String, BigDecimal>comparingByValue().reversed())
                .limit(6)
                .map(e -> ReportsOverviewResponse.BreakdownItem.builder()
                        .label(e.getKey())
                        .amount(e.getValue().setScale(2, RoundingMode.HALF_UP))
                        .sharePct(ReportSupport.percentOf(e.getValue(), totalCategoryRev))
                        .build())
                .toList();

        // Payment Method Breakdown
        BigDecimal totalPayments = paymentAmountMap.values().stream()
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        List<ReportsOverviewResponse.PaymentBreakdownItem> paymentMethodBreakdown = paymentAmountMap.entrySet().stream()
                .sorted(Map.Entry.<String, BigDecimal>comparingByValue().reversed())
                .map(e -> ReportsOverviewResponse.PaymentBreakdownItem.builder()
                        .method(e.getKey())
                        .amount(e.getValue().setScale(2, RoundingMode.HALF_UP))
                        .transactions(paymentCountMap.getOrDefault(e.getKey(), 0L))
                        .sharePct(ReportSupport.percentOf(e.getValue(), totalPayments))
                        .build())
                .toList();

        // Top Selling Products (top 5)
        List<ReportsOverviewResponse.RankedItem> topSellingProducts = topItemsMap.values().stream()
                .sorted(Comparator.comparing((ItemAggregate a) -> a.revenue).reversed())
                .limit(5)
                .map(a -> ReportsOverviewResponse.RankedItem.builder()
                        .name(a.name)
                        .subtitle(a.count + " " + a.unitSuffix)
                        .revenue(a.revenue.setScale(2, RoundingMode.HALF_UP))
                        .count(a.count)
                        .build())
                .toList();

        // Top Requested Services (top 5)
        List<ReportsOverviewResponse.RankedItem> topRequestedServices = topServicesMap.values().stream()
                .sorted(Comparator.comparing((ItemAggregate a) -> a.count).reversed()
                        .thenComparing(Comparator.comparing((ItemAggregate a) -> a.revenue).reversed()))
                .limit(5)
                .map(a -> ReportsOverviewResponse.RankedItem.builder()
                        .name(a.name)
                        .subtitle(a.count + " jobs completed")
                        .revenue(a.revenue.setScale(2, RoundingMode.HALF_UP))
                        .count(a.count)
                        .build())
                .toList();

        // Mechanic Commissions & Services Table
        BigDecimal totalMechanicGross = mechanicAggMap.values().stream()
                .map(m -> m.grossFee)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        List<ReportsOverviewResponse.MechanicCommissionItem> mechanicCommissions = new ArrayList<>();
        List<ReportsOverviewResponse.ServiceMechanicRow> serviceRows = new ArrayList<>();

        mechanicAggMap.values().stream()
                .sorted(Comparator.comparing((MechanicAggregate m) -> m.grossFee).reversed()
                        .thenComparing(m -> m.mechanicName, String.CASE_INSENSITIVE_ORDER))
                .forEach(ma -> {
                    BigDecimal gross = ma.grossFee.setScale(2, RoundingMode.HALF_UP);
                    BigDecimal mechShare = gross.multiply(mechanicRate).setScale(2, RoundingMode.HALF_UP);
                    BigDecimal stShare = gross.subtract(mechShare).setScale(2, RoundingMode.HALF_UP);
                    String topService = ma.serviceCounts.entrySet().stream()
                            .max(Map.Entry.comparingByValue())
                            .map(Map.Entry::getKey)
                            .orElse("—");

                    mechanicCommissions.add(ReportsOverviewResponse.MechanicCommissionItem.builder()
                            .mechanicName(ma.mechanicName)
                            .jobs(ma.jobs)
                            .grossFee(gross)
                            .mechanicShare(mechShare)
                            .storeShare(stShare)
                            .sharePct(ReportSupport.percentOf(gross, totalMechanicGross))
                            .build());

                    serviceRows.add(ReportsOverviewResponse.ServiceMechanicRow.builder()
                            .mechanic(ma.mechanicName)
                            .jobs(ma.jobs)
                            .topService(topService)
                            .gross(gross)
                            .mechanicShare(mechShare)
                            .storeShare(stShare)
                            .build());
                });

        return new Section(
                grossRevenue,
                completedInvoices,
                estimatedProfit,
                serviceRevenue,
                serviceJobsCount,
                dailySalesTrend,
                categoryRevenueShare,
                paymentMethodBreakdown,
                topSellingProducts,
                topRequestedServices,
                mechanicCommissions,
                serviceRows,
                salesRows
        );
    }

    private String resolvePaymentMethod(Sale sale) {
        if (sale.getPayments() == null || sale.getPayments().isEmpty()) {
            return "Cash";
        }
        Payment first = sale.getPayments().get(0);
        return first.getPaymentMethod() != null && !first.getPaymentMethod().isBlank()
                ? first.getPaymentMethod().trim()
                : "Cash";
    }

    private static final class ItemAggregate {
        final String name;
        final String unitSuffix;
        BigDecimal revenue = BigDecimal.ZERO;
        long count = 0;

        ItemAggregate(String name, String unitSuffix) {
            this.name = name;
            this.unitSuffix = unitSuffix;
        }
    }

    private static final class MechanicAggregate {
        final String mechanicName;
        long jobs = 0;
        BigDecimal grossFee = BigDecimal.ZERO;
        final Map<String, Long> serviceCounts = new LinkedHashMap<>();

        MechanicAggregate(String mechanicName) {
            this.mechanicName = mechanicName;
        }
    }
}
