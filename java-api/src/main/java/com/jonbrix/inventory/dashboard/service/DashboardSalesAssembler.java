package com.jonbrix.inventory.dashboard.service;

import com.jonbrix.inventory.catalog.model.Product;
import com.jonbrix.inventory.dashboard.dto.DashboardOverviewResponse;
import com.jonbrix.inventory.inventory.model.Inventory;
import com.jonbrix.inventory.inventory.repository.InventoryRepository;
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
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Builds the sales side of the dashboard overview: today's revenue and
 * transaction count, all-time revenue, the last 15 days sales chart, and the
 * top-selling products (by revenue, then units). Derived from non-voided,
 * non-refunded sales.
 */
@Component
@RequiredArgsConstructor
class DashboardSalesAssembler {

    private static final int CHART_DAYS = 15;
    private static final int TOP_SELLING_LIMIT = 5;

    private final SaleRepository saleRepository;
    private final InventoryRepository inventoryRepository;

    /** The sales-derived figures consumed by the dashboard overview. */
    record Section(
            BigDecimal todayRevenue,
            long todayTransactions,
            BigDecimal totalRevenue,
            String dateRangeLabel,
            List<DashboardOverviewResponse.DailySalesPoint> chartPoints,
            List<DashboardOverviewResponse.TopSellingProductItem> topSellingProducts
    ) {
    }

    Section assemble() {
        LocalDate today = LocalDate.now();
        LocalDate startDate = today.minusDays(CHART_DAYS - 1);

        List<Sale> sales = saleRepository.findAllNonVoidedWithItems();

        BigDecimal todayRevenue = BigDecimal.ZERO;
        long todayTransactions = 0;
        BigDecimal totalRevenue = BigDecimal.ZERO;

        Map<LocalDate, BigDecimal> dailyRevenue = new LinkedHashMap<>();
        Map<LocalDate, Long> dailyTransactions = new LinkedHashMap<>();
        for (int i = 0; i < CHART_DAYS; i++) {
            LocalDate d = startDate.plusDays(i);
            dailyRevenue.put(d, BigDecimal.ZERO);
            dailyTransactions.put(d, 0L);
        }

        for (Sale sale : sales) {
            if ("Refunded".equalsIgnoreCase(sale.getStatus())) {
                continue;
            }
            BigDecimal saleTotal = computeSaleTotal(sale);
            totalRevenue = totalRevenue.add(saleTotal);

            LocalDate invDate = sale.getInvoiceDate();
            if (today.equals(invDate)) {
                todayRevenue = todayRevenue.add(saleTotal);
                todayTransactions++;
            }
            if (invDate != null && dailyRevenue.containsKey(invDate)) {
                dailyRevenue.put(invDate, dailyRevenue.get(invDate).add(saleTotal));
                dailyTransactions.put(invDate, dailyTransactions.get(invDate) + 1);
            }
        }

        List<DashboardOverviewResponse.DailySalesPoint> chartPoints = new ArrayList<>();
        for (Map.Entry<LocalDate, BigDecimal> entry : dailyRevenue.entrySet()) {
            chartPoints.add(DashboardOverviewResponse.DailySalesPoint.builder()
                    .label(entry.getKey().format(DashboardSupport.CHART_DAY_FMT))
                    .revenue(entry.getValue().setScale(2, RoundingMode.HALF_UP))
                    .transactions(dailyTransactions.getOrDefault(entry.getKey(), 0L))
                    .build());
        }

        String dateRangeLabel = startDate.format(DashboardSupport.CHART_DAY_FMT)
                + " – " + today.format(DashboardSupport.SHORT_DATE_FMT);

        return new Section(
                todayRevenue.setScale(2, RoundingMode.HALF_UP),
                todayTransactions,
                totalRevenue.setScale(2, RoundingMode.HALF_UP),
                dateRangeLabel,
                chartPoints,
                buildTopSellingProducts(sales)
        );
    }

    /** Ranks the products with the highest revenue (ties broken by units sold). */
    private List<DashboardOverviewResponse.TopSellingProductItem> buildTopSellingProducts(List<Sale> sales) {
        Map<Long, Product> productsById = new HashMap<>();
        Map<Long, BigDecimal> revenueByProduct = new HashMap<>();
        Map<Long, Long> unitsByProduct = new HashMap<>();

        for (Sale sale : sales) {
            if ("Refunded".equalsIgnoreCase(sale.getStatus())) {
                continue;
            }
            for (SoldItem item : sale.getItems()) {
                Product product = item.getProduct();
                if (product == null || Boolean.TRUE.equals(product.getIsService())) {
                    continue;
                }
                Long pid = product.getProductId();
                int qty = item.getQuantity() == null ? 0 : item.getQuantity();
                BigDecimal lineRev = item.getUnitPrice().multiply(BigDecimal.valueOf(qty));

                productsById.putIfAbsent(pid, product);
                revenueByProduct.merge(pid, lineRev, BigDecimal::add);
                unitsByProduct.merge(pid, (long) qty, Long::sum);
            }
        }

        if (productsById.isEmpty()) {
            return List.of();
        }

        List<Long> topIds = productsById.keySet().stream()
                .sorted(Comparator
                        .comparing((Long id) -> revenueByProduct.getOrDefault(id, BigDecimal.ZERO)).reversed()
                        .thenComparing(Comparator.comparing((Long id) -> unitsByProduct.getOrDefault(id, 0L)).reversed()))
                .limit(TOP_SELLING_LIMIT)
                .toList();

        Map<Long, Inventory> inventoryByProduct = new HashMap<>();
        for (Inventory inv : inventoryRepository.findByProductProductIdIn(topIds)) {
            if (inv.getDeletedAt() == null && inv.getPurgedAt() == null) {
                inventoryByProduct.put(inv.getProduct().getProductId(), inv);
            }
        }

        List<DashboardOverviewResponse.TopSellingProductItem> result = new ArrayList<>();
        for (Long pid : topIds) {
            Product product = productsById.get(pid);
            Inventory inv = inventoryByProduct.get(pid);
            int stock = inv != null && inv.getQuantity() != null ? inv.getQuantity() : 0;
            int reorder = inv != null && inv.getReorderLevel() != null ? inv.getReorderLevel() : 10;
            String status = stock <= 0 ? "Out of Stock" : (stock <= reorder ? "Low Stock" : "Normal");

            result.add(DashboardOverviewResponse.TopSellingProductItem.builder()
                    .productId(pid)
                    .productName(product.getProductName())
                    .sku(product.getSku())
                    .revenue(revenueByProduct.getOrDefault(pid, BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP))
                    .unitsSold(unitsByProduct.getOrDefault(pid, 0L))
                    .currentStock(stock)
                    .status(status)
                    .build());
        }
        return result;
    }

    /** Line total of a sale: item subtotal plus tax and service charge. */
    private BigDecimal computeSaleTotal(Sale sale) {
        BigDecimal subtotal = BigDecimal.ZERO;
        for (SoldItem item : sale.getItems()) {
            subtotal = subtotal.add(item.getUnitPrice().multiply(BigDecimal.valueOf(item.getQuantity())));
        }
        BigDecimal tax = sale.getTaxAmount() == null ? BigDecimal.ZERO : sale.getTaxAmount();
        BigDecimal serviceCharge = sale.getServiceCharge() == null ? BigDecimal.ZERO : sale.getServiceCharge();
        return subtotal.add(tax).add(serviceCharge);
    }
}
