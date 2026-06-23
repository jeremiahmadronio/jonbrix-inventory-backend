package com.jonbrix.inventory.dashboard.service;

import com.jonbrix.inventory.catalog.model.Product;
import com.jonbrix.inventory.dashboard.dto.DashboardOverviewResponse;
import com.jonbrix.inventory.inventory.model.Inventory;
import com.jonbrix.inventory.inventory.repository.InventoryRepository;
import com.jonbrix.inventory.mechanics.repository.MechanicRepository;
import com.jonbrix.inventory.purchasing.repository.PurchaseOrderRepository;
import com.jonbrix.inventory.sales.model.Sale;
import com.jonbrix.inventory.sales.model.SoldItem;
import com.jonbrix.inventory.sales.repository.SaleRepository;
import com.jonbrix.inventory.shared.audit.model.AuditLog;
import com.jonbrix.inventory.shared.audit.repository.AuditLogRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class DashboardService {

    private static final DateTimeFormatter SHORT_DATE_FMT = DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH);
    private static final DateTimeFormatter RANGE_FMT = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH);

    private final SaleRepository saleRepository;
    private final InventoryRepository inventoryRepository;
    private final PurchaseOrderRepository purchaseOrderRepository;
    private final MechanicRepository mechanicRepository;
    private final AuditLogRepository auditLogRepository;

    @Transactional(readOnly = true)
    public DashboardOverviewResponse getOverview() {
        LocalDate today = LocalDate.now();
        LocalDate startDate = today.minusDays(14);

        List<Sale> sales = saleRepository.findAllNonVoidedWithItems();

        BigDecimal todayRevenue = BigDecimal.ZERO;
        long todayTransactions = 0;
        BigDecimal totalRevenue = BigDecimal.ZERO;

        Map<LocalDate, BigDecimal> dailyRevenue = new LinkedHashMap<>();
        Map<LocalDate, Long> dailyTransactions = new LinkedHashMap<>();
        for (int i = 0; i < 15; i++) {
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
                    .label(entry.getKey().format(SHORT_DATE_FMT))
                    .revenue(entry.getValue().setScale(2, RoundingMode.HALF_UP))
                    .transactions(dailyTransactions.getOrDefault(entry.getKey(), 0L))
                    .build());
        }

        long totalProducts = inventoryRepository.countAllActiveItems();
        long lowStockCount = inventoryRepository.countLowStockItems();
        long outOfStockCount = inventoryRepository.countOutOfStockItems();
        long pendingOrders = purchaseOrderRepository.countByStatusNonDeleted("Pending");
        long activeMechanics = mechanicRepository.countActive();

        List<DashboardOverviewResponse.StockAlertItem> stockAlerts = inventoryRepository
                .findLowOrOutOfStockItems(PageRequest.of(0, 5))
                .stream()
                .map(this::toStockAlert)
                .toList();

        List<DashboardOverviewResponse.RecentActivityItem> recentActivities = auditLogRepository
                .findRecentWithUser(PageRequest.of(0, 6))
                .stream()
                .map(this::toRecentActivity)
                .toList();

        List<DashboardOverviewResponse.TopSellingProductItem> topSellingProducts =
                buildTopSellingProducts(sales);

        String dateRangeLabel = startDate.format(SHORT_DATE_FMT) + " – " + today.format(RANGE_FMT);

        return DashboardOverviewResponse.builder()
                .todaySalesRevenue(todayRevenue.setScale(2, RoundingMode.HALF_UP))
                .todayTransactions(todayTransactions)
                .totalRevenue(totalRevenue.setScale(2, RoundingMode.HALF_UP))
                .totalProducts(totalProducts)
                .lowStockCount(lowStockCount)
                .outOfStockCount(outOfStockCount)
                .pendingOrdersCount(pendingOrders)
                .activeMechanicsCount(activeMechanics)
                .dateRangeLabel(dateRangeLabel)
                .last15DaysSales(chartPoints)
                .stockAlerts(stockAlerts)
                .recentActivities(recentActivities)
                .topSellingProducts(topSellingProducts)
                .build();
    }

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
                .limit(5)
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

    private BigDecimal computeSaleTotal(Sale sale) {
        BigDecimal subtotal = BigDecimal.ZERO;
        for (SoldItem item : sale.getItems()) {
            subtotal = subtotal.add(item.getUnitPrice().multiply(BigDecimal.valueOf(item.getQuantity())));
        }
        BigDecimal tax = sale.getTaxAmount() == null ? BigDecimal.ZERO : sale.getTaxAmount();
        BigDecimal serviceCharge = sale.getServiceCharge() == null ? BigDecimal.ZERO : sale.getServiceCharge();
        return subtotal.add(tax).add(serviceCharge);
    }

    private DashboardOverviewResponse.StockAlertItem toStockAlert(Inventory inv) {
        int qty = inv.getQuantity() == null ? 0 : inv.getQuantity();
        int reorder = inv.getReorderLevel() == null ? 0 : inv.getReorderLevel();
        String status = qty <= 0 ? "Out of Stock" : "Low Stock";
        return DashboardOverviewResponse.StockAlertItem.builder()
                .inventoryId(inv.getInventoryId())
                .productName(inv.getProduct().getProductName())
                .sku(inv.getProduct().getSku())
                .categoryName(inv.getProduct().getCategory() != null
                        ? inv.getProduct().getCategory().getCategoryName()
                        : "Uncategorized")
                .quantity(qty)
                .reorderLevel(reorder)
                .status(status)
                .build();
    }

    private DashboardOverviewResponse.RecentActivityItem toRecentActivity(AuditLog log) {
        return DashboardOverviewResponse.RecentActivityItem.builder()
                .logId(log.getLogId())
                .action(log.getAction())
                .entityType(log.getEntityType())
                .details(log.getDetails())
                .actorName(log.getUser() != null ? log.getUser().getFullName() : "System")
                .createdAt(log.getCreatedAt())
                .build();
    }
}
