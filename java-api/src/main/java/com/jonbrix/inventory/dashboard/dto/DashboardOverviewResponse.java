package com.jonbrix.inventory.dashboard.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * Dashboard landing-page payload: headline KPIs (sales, stock, orders,
 * mechanics) plus the 15-day sales chart, stock alerts, recent activity, and
 * top-selling products.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DashboardOverviewResponse {

    private BigDecimal todaySalesRevenue;
    private long todayTransactions;
    private BigDecimal totalRevenue;
    private long totalProducts;
    private long lowStockCount;
    private long outOfStockCount;
    private long pendingOrdersCount;
    private long activeMechanicsCount;
    private String dateRangeLabel;

    private List<DailySalesPoint> last15DaysSales;
    private List<StockAlertItem> stockAlerts;
    private List<RecentActivityItem> recentActivities;
    private List<TopSellingProductItem> topSellingProducts;

    /** A single day on the sales chart. */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class DailySalesPoint {
        private String label;
        private BigDecimal revenue;
        private long transactions;
    }

    /** A low- or out-of-stock inventory item surfaced as an alert. */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class StockAlertItem {
        private Long inventoryId;
        private String productName;
        private String sku;
        private String categoryName;
        private int quantity;
        private int reorderLevel;
        private String status;
    }

    /** A recent audit-log entry shown in the activity feed. */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class RecentActivityItem {
        private Long logId;
        private String action;
        private String entityType;
        private String details;
        private String actorName;
        private OffsetDateTime createdAt;
    }

    /** A top-selling product with its revenue, units sold, and current stock. */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class TopSellingProductItem {
        private Long productId;
        private String productName;
        private String sku;
        private BigDecimal revenue;
        private long unitsSold;
        private int currentStock;
        private String status;
    }
}
