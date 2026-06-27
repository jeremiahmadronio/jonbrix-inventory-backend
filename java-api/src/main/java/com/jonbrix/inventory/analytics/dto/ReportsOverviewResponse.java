package com.jonbrix.inventory.analytics.dto;

import lombok.Builder;
import lombok.Getter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

@Getter
@Builder
public class ReportsOverviewResponse {

    private LocalDate fromDate;
    private LocalDate toDate;
    private int mechanicSharePercent;
    private int storeSharePercent;

    private SummaryKpis kpis;
    private List<DailyTrendPoint> dailySalesTrend;
    private List<BreakdownItem> categoryRevenueShare;
    private List<PaymentBreakdownItem> paymentMethodBreakdown;
    private List<RankedItem> topSellingProducts;
    private List<MechanicCommissionItem> mechanicCommissions;
    private List<RankedItem> topRequestedServices;
    private StockHealthSummary stockHealth;
    private ReportTables tables;

    @Getter
    @Builder
    public static class SummaryKpis {
        private BigDecimal grossRevenue;
        private long completedInvoices;
        private BigDecimal estimatedProfit;
        private BigDecimal serviceRevenue;
        private long serviceJobsCount;
        private BigDecimal inventoryRetailValue;
        private long activeProductsCount;
    }

    @Getter
    @Builder
    public static class DailyTrendPoint {
        private String label;
        private BigDecimal revenue;
        private long transactions;
    }

    @Getter
    @Builder
    public static class BreakdownItem {
        private String label;
        private BigDecimal amount;
        private double sharePct;
    }

    @Getter
    @Builder
    public static class PaymentBreakdownItem {
        private String method;
        private BigDecimal amount;
        private long transactions;
        private double sharePct;
    }

    @Getter
    @Builder
    public static class RankedItem {
        private String name;
        private String subtitle;
        private BigDecimal revenue;
        private long count;
    }

    @Getter
    @Builder
    public static class MechanicCommissionItem {
        private String mechanicName;
        private long jobs;
        private BigDecimal grossFee;
        private BigDecimal mechanicShare;
        private BigDecimal storeShare;
        private double sharePct;
    }

    @Getter
    @Builder
    public static class StockHealthSummary {
        private long totalProducts;
        private long normalCount;
        private double normalPct;
        private long lowCount;
        private double lowPct;
        private long outCount;
        private double outPct;
    }

    @Getter
    @Builder
    public static class ReportTables {
        private List<SalesRow> sales;
        private List<InventoryRow> inventory;
        private List<ProductCategoryRow> productCategory;
        private List<SupplierRow> suppliers;
        private List<OrderReturnRow> ordersReturns;
        private List<ServiceMechanicRow> services;
        private List<CashierShiftRow> cashierShifts;
    }

    @Getter
    @Builder
    public static class SalesRow {
        private String invoice;
        private String date;
        private String cashier;
        private String payment;
        private int items;
        private BigDecimal total;
        private String status;
    }

    @Getter
    @Builder
    public static class InventoryRow {
        private String product;
        private String category;
        private String onHand;
        private int reorder;
        private String status;
    }

    @Getter
    @Builder
    public static class ProductCategoryRow {
        private String category;
        private long products;
        private long units;
        private BigDecimal costValue;
        private BigDecimal retailValue;
        private double marginPct;
    }

    @Getter
    @Builder
    public static class SupplierRow {
        private String supplier;
        private long orders;
        private long received;
        private long units;
        private long returns;
        private double fulfillmentPct;
    }

    @Getter
    @Builder
    public static class OrderReturnRow {
        private String code;
        private String type;
        private String party;
        private String date;
        private int qty;
        private String status;
    }

    @Getter
    @Builder
    public static class ServiceMechanicRow {
        private String mechanic;
        private long jobs;
        private String topService;
        private BigDecimal gross;
        private BigDecimal mechanicShare;
        private BigDecimal storeShare;
    }

    @Getter
    @Builder
    public static class CashierShiftRow {
        private String cashier;
        private String opened;
        private BigDecimal starting;
        private BigDecimal sales;
        private BigDecimal expected;
        private BigDecimal actual;
        private String status;
    }
}
