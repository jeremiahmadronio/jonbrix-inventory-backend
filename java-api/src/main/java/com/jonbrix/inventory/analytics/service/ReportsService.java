package com.jonbrix.inventory.analytics.service;

import com.jonbrix.inventory.analytics.dto.ReportsOverviewResponse;
import com.jonbrix.inventory.catalog.model.Product;
import com.jonbrix.inventory.catalog.model.Supplier;
import com.jonbrix.inventory.catalog.repository.SupplierRepository;
import com.jonbrix.inventory.inventory.model.Inventory;
import com.jonbrix.inventory.inventory.repository.InventoryRepository;
import com.jonbrix.inventory.mechanics.model.Mechanic;
import com.jonbrix.inventory.mechanics.repository.MechanicRepository;
import com.jonbrix.inventory.purchasing.model.PurchaseOrder;
import com.jonbrix.inventory.purchasing.model.PurchaseOrderItem;
import com.jonbrix.inventory.purchasing.repository.PurchaseOrderRepository;
import com.jonbrix.inventory.returns.model.CustomerReturn;
import com.jonbrix.inventory.returns.model.CustomerReturnItem;
import com.jonbrix.inventory.returns.model.SupplierReturn;
import com.jonbrix.inventory.returns.model.SupplierReturnItem;
import com.jonbrix.inventory.returns.repository.CustomerReturnRepository;
import com.jonbrix.inventory.returns.repository.SupplierReturnRepository;
import com.jonbrix.inventory.sales.model.CashDrawerShift;
import com.jonbrix.inventory.sales.model.Payment;
import com.jonbrix.inventory.sales.model.Sale;
import com.jonbrix.inventory.sales.model.SoldItem;
import com.jonbrix.inventory.sales.repository.CashDrawerShiftRepository;
import com.jonbrix.inventory.sales.repository.SaleRepository;
import com.jonbrix.inventory.shared.settings.model.SystemSetting;
import com.jonbrix.inventory.shared.settings.repository.SystemSettingRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Service
@RequiredArgsConstructor
public class ReportsService {

    private static final String COMMISSION_RATE_KEY = "mechanic_commission_rate";
    private static final int DEFAULT_MECHANIC_SHARE = 60;
    private static final ZoneId MANILA_ZONE = ZoneId.of("Asia/Manila");
    private static final DateTimeFormatter SHORT_DATE_FMT = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter CHART_DAY_FMT = DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH);

    private final SaleRepository saleRepository;
    private final InventoryRepository inventoryRepository;
    private final SupplierRepository supplierRepository;
    private final PurchaseOrderRepository purchaseOrderRepository;
    private final SupplierReturnRepository supplierReturnRepository;
    private final CustomerReturnRepository customerReturnRepository;
    private final MechanicRepository mechanicRepository;
    private final CashDrawerShiftRepository shiftRepository;
    private final SystemSettingRepository systemSettingRepository;

    @Transactional(readOnly = true)
    public ReportsOverviewResponse getOverview(LocalDate fromDate, LocalDate toDate) {
        int mechanicSharePct = resolveMechanicSharePercent();
        int storeSharePct = 100 - mechanicSharePct;
        BigDecimal mechanicRate = BigDecimal.valueOf(mechanicSharePct)
                .divide(BigDecimal.valueOf(100), 4, RoundingMode.HALF_UP);
        BigDecimal storeRate = BigDecimal.valueOf(storeSharePct)
                .divide(BigDecimal.valueOf(100), 4, RoundingMode.HALF_UP);

        // 1. Load active (non-voided) sales filtered by date range
        List<Sale> allSales = saleRepository.findAllNonVoidedWithItems().stream()
                .filter(s -> isWithinDateRange(s.getInvoiceDate(), fromDate, toDate))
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
                LocalDate invDate = sale.getInvoiceDate() != null ? sale.getInvoiceDate() : LocalDate.now(MANILA_ZONE);
                dailyRevenueMap.merge(invDate, saleTotal, BigDecimal::add);
                dailyTxnMap.merge(invDate, 1L, Long::sum);

                paymentAmountMap.merge(paymentMethod, saleTotal, BigDecimal::add);
                paymentCountMap.merge(paymentMethod, 1L, Long::sum);
            }

            salesRows.add(ReportsOverviewResponse.SalesRow.builder()
                    .invoice(String.format("INV-%06d", sale.getInvoiceId()))
                    .date(formatDate(sale.getInvoiceDate()))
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
                    .label(entry.getKey().format(CHART_DAY_FMT))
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
                        .sharePct(percentOf(e.getValue(), totalCategoryRev))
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
                        .sharePct(percentOf(e.getValue(), totalPayments))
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
                            .sharePct(percentOf(gross, totalMechanicGross))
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

        // 2. Active Inventory & Product/Category Valuation (strictly excluding deleted, purged, archived, and services)
        List<Inventory> activeInventory = inventoryRepository.findAll().stream()
                .filter(inv -> inv.getDeletedAt() == null
                        && inv.getPurgedAt() == null
                        && !"Deleted".equalsIgnoreCase(inv.getStatus())
                        && !"Archived".equalsIgnoreCase(inv.getStatus()))
                .filter(inv -> {
                    Product p = inv.getProduct();
                    return p != null
                            && p.getDeletedAt() == null
                            && p.getPurgedAt() == null
                            && !"Deleted".equalsIgnoreCase(p.getStatus())
                            && !"Archived".equalsIgnoreCase(p.getStatus())
                            && !Boolean.TRUE.equals(p.getIsService());
                })
                .sorted(Comparator.comparingInt((Inventory i) -> i.getQuantity() != null ? i.getQuantity() : 0)
                        .thenComparing(i -> i.getProduct().getProductName(), String.CASE_INSENSITIVE_ORDER))
                .toList();

        long normalCount = 0;
        long lowCount = 0;
        long outCount = 0;
        BigDecimal inventoryRetailValue = BigDecimal.ZERO;

        List<ReportsOverviewResponse.InventoryRow> inventoryRows = new ArrayList<>();
        Map<String, CategoryValuationAggregate> catValuationMap = new LinkedHashMap<>();

        for (Inventory inv : activeInventory) {
            Product p = inv.getProduct();
            int qty = inv.getQuantity() != null ? inv.getQuantity() : 0;
            int reorder = inv.getReorderLevel() != null ? inv.getReorderLevel() : 0;
            String stockStatus;
            if (qty <= 0) {
                outCount++;
                stockStatus = "Out of Stock";
            } else if (qty <= reorder) {
                lowCount++;
                stockStatus = "Low Stock";
            } else {
                normalCount++;
                stockStatus = "Normal Stock";
            }

            BigDecimal costPrice = p.getUnitPrice() != null ? p.getUnitPrice() : BigDecimal.ZERO;
            BigDecimal posPrice = p.getPosPrice() != null ? p.getPosPrice() : BigDecimal.ZERO;
            BigDecimal itemCostVal = costPrice.multiply(BigDecimal.valueOf(Math.max(0, qty)));
            BigDecimal itemRetailVal = posPrice.multiply(BigDecimal.valueOf(Math.max(0, qty)));
            inventoryRetailValue = inventoryRetailValue.add(itemRetailVal);

            String catName = p.getCategory() != null ? p.getCategory().getCategoryName() : "Uncategorized";
            String unit = p.getUnitOfMeasurement() != null ? p.getUnitOfMeasurement() : "PCS";

            inventoryRows.add(ReportsOverviewResponse.InventoryRow.builder()
                    .product(p.getProductName())
                    .category(catName)
                    .onHand(qty + " " + unit)
                    .reorder(reorder)
                    .status(stockStatus)
                    .build());

            CategoryValuationAggregate cva = catValuationMap.computeIfAbsent(catName, CategoryValuationAggregate::new);
            cva.products++;
            cva.units += Math.max(0, qty);
            cva.costValue = cva.costValue.add(itemCostVal);
            cva.retailValue = cva.retailValue.add(itemRetailVal);
        }

        long activeProductsCount = activeInventory.size();
        ReportsOverviewResponse.StockHealthSummary stockHealth = ReportsOverviewResponse.StockHealthSummary.builder()
                .totalProducts(activeProductsCount)
                .normalCount(normalCount)
                .normalPct(percentOf(normalCount, activeProductsCount))
                .lowCount(lowCount)
                .lowPct(percentOf(lowCount, activeProductsCount))
                .outCount(outCount)
                .outPct(percentOf(outCount, activeProductsCount))
                .build();

        List<ReportsOverviewResponse.ProductCategoryRow> productCategoryRows = catValuationMap.values().stream()
                .sorted(Comparator.comparing((CategoryValuationAggregate c) -> c.retailValue).reversed())
                .map(c -> {
                    BigDecimal cost = c.costValue.setScale(2, RoundingMode.HALF_UP);
                    BigDecimal retail = c.retailValue.setScale(2, RoundingMode.HALF_UP);
                    double marginPct = retail.compareTo(BigDecimal.ZERO) > 0
                            ? retail.subtract(cost)
                                    .multiply(BigDecimal.valueOf(100))
                                    .divide(retail, 1, RoundingMode.HALF_UP)
                                    .doubleValue()
                            : 0.0;
                    return ReportsOverviewResponse.ProductCategoryRow.builder()
                            .category(c.category)
                            .products(c.products)
                            .units(c.units)
                            .costValue(cost)
                            .retailValue(retail)
                            .marginPct(marginPct)
                            .build();
                })
                .toList();

        // 3. Active Suppliers + Purchase Orders + Supplier Returns + Customer Returns (strictly excluding deleted/purged/archived)
        List<Supplier> activeSuppliers = supplierRepository.findAllActive();
        Map<Long, SupplierAggregate> supplierAggMap = new LinkedHashMap<>();
        for (Supplier sup : activeSuppliers) {
            supplierAggMap.put(sup.getSupplierId(), new SupplierAggregate(sup.getSupplierName()));
        }

        List<PurchaseOrder> activeOrders = purchaseOrderRepository.findAll().stream()
                .filter(o -> o.getDeletedAt() == null
                        && o.getPurgedAt() == null
                        && !"Deleted".equalsIgnoreCase(o.getStatus())
                        && !"Archived".equalsIgnoreCase(o.getStatus()))
                .filter(o -> isWithinDateRange(toLocalDate(o.getCreatedAt()), fromDate, toDate))
                .toList();

        List<SupplierReturn> activeSupplierReturns = supplierReturnRepository.findAll().stream()
                .filter(r -> r.getDeletedAt() == null
                        && r.getPurgedAt() == null
                        && !"Deleted".equalsIgnoreCase(r.getStatus())
                        && !"Archived".equalsIgnoreCase(r.getStatus()))
                .filter(r -> isWithinDateRange(toLocalDate(r.getCreatedAt()), fromDate, toDate))
                .toList();

        List<CustomerReturn> activeCustomerReturns = customerReturnRepository.findAll().stream()
                .filter(r -> r.getDeletedAt() == null
                        && r.getPurgedAt() == null
                        && !"Deleted".equalsIgnoreCase(r.getStatus())
                        && !"Archived".equalsIgnoreCase(r.getStatus()))
                .filter(r -> isWithinDateRange(r.getReturnDate(), fromDate, toDate))
                .toList();

        List<OrderReturnEntry> orderReturnEntries = new ArrayList<>();

        for (PurchaseOrder o : activeOrders) {
            int qty = 0;
            if (o.getItems() != null) {
                for (PurchaseOrderItem item : o.getItems()) {
                    qty += item.getQuantity() != null ? item.getQuantity() : 0;
                }
            }
            String supplierName = o.getSupplier() != null ? o.getSupplier().getSupplierName() : "—";
            if (o.getSupplier() != null && supplierAggMap.containsKey(o.getSupplier().getSupplierId())) {
                SupplierAggregate sa = supplierAggMap.get(o.getSupplier().getSupplierId());
                sa.orders++;
                if ("Received".equalsIgnoreCase(o.getStatus())) {
                    sa.received++;
                    sa.units += qty;
                }
            }
            orderReturnEntries.add(new OrderReturnEntry(
                    o.getCreatedAt(),
                    ReportsOverviewResponse.OrderReturnRow.builder()
                            .code(o.getOrderCode())
                            .type("Purchase Order")
                            .party(supplierName)
                            .date(formatDate(toLocalDate(o.getCreatedAt())))
                            .qty(qty)
                            .status(o.getStatus())
                            .build()
            ));
        }

        for (SupplierReturn sr : activeSupplierReturns) {
            int qty = 0;
            if (sr.getItems() != null) {
                for (SupplierReturnItem item : sr.getItems()) {
                    qty += item.getQuantity() != null ? item.getQuantity() : 0;
                }
            }
            String supplierName = sr.getSupplier() != null ? sr.getSupplier().getSupplierName() : "—";
            if (sr.getSupplier() != null && supplierAggMap.containsKey(sr.getSupplier().getSupplierId())) {
                supplierAggMap.get(sr.getSupplier().getSupplierId()).returns++;
            }
            orderReturnEntries.add(new OrderReturnEntry(
                    sr.getCreatedAt(),
                    ReportsOverviewResponse.OrderReturnRow.builder()
                            .code(String.format("SR-%06d", sr.getReturnId()))
                            .type("Supplier Return")
                            .party(supplierName)
                            .date(formatDate(toLocalDate(sr.getCreatedAt())))
                            .qty(qty)
                            .status(sr.getStatus())
                            .build()
            ));
        }

        for (CustomerReturn cr : activeCustomerReturns) {
            int qty = 0;
            if (cr.getItems() != null) {
                for (CustomerReturnItem item : cr.getItems()) {
                    qty += item.getQuantity() != null ? item.getQuantity() : 0;
                }
            }
            String invoiceRef = cr.getSale() != null
                    ? String.format("INV-%06d (%s)", cr.getSale().getInvoiceId(), cr.getReturnType())
                    : cr.getReturnType();
            orderReturnEntries.add(new OrderReturnEntry(
                    cr.getCreatedAt(),
                    ReportsOverviewResponse.OrderReturnRow.builder()
                            .code(cr.getRmaNumber())
                            .type("Customer Return")
                            .party(invoiceRef)
                            .date(formatDate(cr.getReturnDate()))
                            .qty(qty)
                            .status(cr.getStatus())
                            .build()
            ));
        }

        orderReturnEntries.sort(Comparator.comparing(
                (OrderReturnEntry e) -> e.sortTime,
                Comparator.nullsLast(Comparator.reverseOrder())
        ));
        List<ReportsOverviewResponse.OrderReturnRow> orderReturnRows = orderReturnEntries.stream()
                .map(e -> e.row)
                .toList();

        List<ReportsOverviewResponse.SupplierRow> supplierRows = supplierAggMap.values().stream()
                .sorted(Comparator.comparingLong((SupplierAggregate s) -> s.units).reversed()
                        .thenComparing(s -> s.supplierName, String.CASE_INSENSITIVE_ORDER))
                .map(s -> ReportsOverviewResponse.SupplierRow.builder()
                        .supplier(s.supplierName)
                        .orders(s.orders)
                        .received(s.received)
                        .units(s.units)
                        .returns(s.returns)
                        .fulfillmentPct(percentOf(s.received, s.orders))
                        .build())
                .toList();

        // 4. Cashier Shifts (filtered by openedAt date range)
        List<ReportsOverviewResponse.CashierShiftRow> shiftRows = shiftRepository.findAll().stream()
                .filter(sh -> isWithinDateRange(toLocalDate(sh.getOpenedAt()), fromDate, toDate))
                .sorted(Comparator.comparing(CashDrawerShift::getOpenedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .map(sh -> {
                    BigDecimal starting = sh.getStartingCash() != null ? sh.getStartingCash() : BigDecimal.ZERO;
                    BigDecimal cashSales = sh.getCashSales() != null ? sh.getCashSales() : BigDecimal.ZERO;
                    BigDecimal expected = starting.add(cashSales).setScale(2, RoundingMode.HALF_UP);
                    BigDecimal actual = sh.getActualCount() != null
                            ? sh.getActualCount().setScale(2, RoundingMode.HALF_UP)
                            : null;
                    return ReportsOverviewResponse.CashierShiftRow.builder()
                            .cashier(sh.getUser() != null ? sh.getUser().getFullName() : "System")
                            .opened(formatDate(toLocalDate(sh.getOpenedAt())))
                            .starting(starting.setScale(2, RoundingMode.HALF_UP))
                            .sales(cashSales.setScale(2, RoundingMode.HALF_UP))
                            .expected(expected)
                            .actual(actual)
                            .status(sh.getStatus())
                            .build();
                })
                .toList();

        return ReportsOverviewResponse.builder()
                .fromDate(fromDate)
                .toDate(toDate)
                .mechanicSharePercent(mechanicSharePct)
                .storeSharePercent(storeSharePct)
                .kpis(ReportsOverviewResponse.SummaryKpis.builder()
                        .grossRevenue(grossRevenue.setScale(2, RoundingMode.HALF_UP))
                        .completedInvoices(completedInvoices)
                        .estimatedProfit(estimatedProfit.setScale(2, RoundingMode.HALF_UP))
                        .serviceRevenue(serviceRevenue.setScale(2, RoundingMode.HALF_UP))
                        .serviceJobsCount(serviceJobsCount)
                        .inventoryRetailValue(inventoryRetailValue.setScale(2, RoundingMode.HALF_UP))
                        .activeProductsCount(activeProductsCount)
                        .build())
                .dailySalesTrend(dailySalesTrend)
                .categoryRevenueShare(categoryRevenueShare)
                .paymentMethodBreakdown(paymentMethodBreakdown)
                .topSellingProducts(topSellingProducts)
                .mechanicCommissions(mechanicCommissions)
                .topRequestedServices(topRequestedServices)
                .stockHealth(stockHealth)
                .tables(ReportsOverviewResponse.ReportTables.builder()
                        .sales(salesRows)
                        .inventory(inventoryRows)
                        .productCategory(productCategoryRows)
                        .suppliers(supplierRows)
                        .ordersReturns(orderReturnRows)
                        .services(serviceRows)
                        .cashierShifts(shiftRows)
                        .build())
                .build();
    }

    private int resolveMechanicSharePercent() {
        return systemSettingRepository.findById(COMMISSION_RATE_KEY)
                .map(SystemSetting::getSettingValue)
                .map(val -> {
                    try {
                        int parsed = Integer.parseInt(val.trim());
                        return Math.max(0, Math.min(100, parsed));
                    } catch (NumberFormatException ex) {
                        return DEFAULT_MECHANIC_SHARE;
                    }
                })
                .orElse(DEFAULT_MECHANIC_SHARE);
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

    private boolean isWithinDateRange(LocalDate target, LocalDate from, LocalDate to) {
        if (from == null && to == null) return true;
        if (target == null) return false;
        if (from != null && target.isBefore(from)) return false;
        if (to != null && target.isAfter(to)) return false;
        return true;
    }

    private LocalDate toLocalDate(OffsetDateTime dt) {
        return dt != null ? dt.atZoneSameInstant(MANILA_ZONE).toLocalDate() : null;
    }

    private String formatDate(LocalDate date) {
        return date != null ? date.format(SHORT_DATE_FMT) : "—";
    }

    private double percentOf(BigDecimal part, BigDecimal total) {
        if (total == null || total.compareTo(BigDecimal.ZERO) <= 0) return 0.0;
        return part.multiply(BigDecimal.valueOf(100))
                .divide(total, 1, RoundingMode.HALF_UP)
                .doubleValue();
    }

    private double percentOf(long part, long total) {
        if (total <= 0) return 0.0;
        return BigDecimal.valueOf(part)
                .multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(total), 1, RoundingMode.HALF_UP)
                .doubleValue();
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

    private static final class CategoryValuationAggregate {
        final String category;
        long products = 0;
        long units = 0;
        BigDecimal costValue = BigDecimal.ZERO;
        BigDecimal retailValue = BigDecimal.ZERO;

        CategoryValuationAggregate(String category) {
            this.category = category;
        }
    }

    private static final class SupplierAggregate {
        final String supplierName;
        long orders = 0;
        long received = 0;
        long units = 0;
        long returns = 0;

        SupplierAggregate(String supplierName) {
            this.supplierName = supplierName;
        }
    }

    private static final class OrderReturnEntry {
        final OffsetDateTime sortTime;
        final ReportsOverviewResponse.OrderReturnRow row;

        OrderReturnEntry(OffsetDateTime sortTime, ReportsOverviewResponse.OrderReturnRow row) {
            this.sortTime = sortTime;
            this.row = row;
        }
    }
}
