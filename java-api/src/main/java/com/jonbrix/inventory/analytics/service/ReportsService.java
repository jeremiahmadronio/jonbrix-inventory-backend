package com.jonbrix.inventory.analytics.service;

import com.jonbrix.inventory.analytics.dto.ReportsOverviewResponse;
import com.jonbrix.inventory.shared.settings.model.SystemSetting;
import com.jonbrix.inventory.shared.settings.repository.SystemSettingRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;

/**
 * Aggregates the reports overview by delegating each section to its dedicated
 * assembler and combining the results into a single response.
 */
@Service
@RequiredArgsConstructor
public class ReportsService {

    private static final String COMMISSION_RATE_KEY = "mechanic_commission_rate";
    private static final int DEFAULT_MECHANIC_SHARE = 60;

    private final SalesReportAssembler salesReportAssembler;
    private final InventoryReportAssembler inventoryReportAssembler;
    private final SupplierReportAssembler supplierReportAssembler;
    private final CashierShiftReportAssembler cashierShiftReportAssembler;
    private final SystemSettingRepository systemSettingRepository;

    @Transactional(readOnly = true)
    public ReportsOverviewResponse getOverview(LocalDate fromDate, LocalDate toDate) {
        int mechanicSharePct = resolveMechanicSharePercent();
        int storeSharePct = 100 - mechanicSharePct;
        BigDecimal mechanicRate = BigDecimal.valueOf(mechanicSharePct)
                .divide(BigDecimal.valueOf(100), 4, RoundingMode.HALF_UP);
        BigDecimal storeRate = BigDecimal.valueOf(storeSharePct)
                .divide(BigDecimal.valueOf(100), 4, RoundingMode.HALF_UP);

        SalesReportAssembler.Section sales =
                salesReportAssembler.assemble(fromDate, toDate, mechanicRate, storeRate);
        InventoryReportAssembler.Section inventory = inventoryReportAssembler.assemble();
        SupplierReportAssembler.Section suppliers = supplierReportAssembler.assemble(fromDate, toDate);
        CashierShiftReportAssembler.Section shifts = cashierShiftReportAssembler.assemble(fromDate, toDate);

        return ReportsOverviewResponse.builder()
                .fromDate(fromDate)
                .toDate(toDate)
                .mechanicSharePercent(mechanicSharePct)
                .storeSharePercent(storeSharePct)
                .kpis(ReportsOverviewResponse.SummaryKpis.builder()
                        .grossRevenue(sales.grossRevenue().setScale(2, RoundingMode.HALF_UP))
                        .completedInvoices(sales.completedInvoices())
                        .estimatedProfit(sales.estimatedProfit().setScale(2, RoundingMode.HALF_UP))
                        .serviceRevenue(sales.serviceRevenue().setScale(2, RoundingMode.HALF_UP))
                        .serviceJobsCount(sales.serviceJobsCount())
                        .inventoryRetailValue(inventory.inventoryRetailValue().setScale(2, RoundingMode.HALF_UP))
                        .activeProductsCount(inventory.activeProductsCount())
                        .build())
                .dailySalesTrend(sales.dailySalesTrend())
                .categoryRevenueShare(sales.categoryRevenueShare())
                .paymentMethodBreakdown(sales.paymentMethodBreakdown())
                .topSellingProducts(sales.topSellingProducts())
                .mechanicCommissions(sales.mechanicCommissions())
                .topRequestedServices(sales.topRequestedServices())
                .stockHealth(inventory.stockHealth())
                .tables(ReportsOverviewResponse.ReportTables.builder()
                        .sales(sales.salesRows())
                        .inventory(inventory.inventoryRows())
                        .productCategory(inventory.productCategoryRows())
                        .suppliers(suppliers.supplierRows())
                        .ordersReturns(suppliers.orderReturnRows())
                        .services(sales.serviceRows())
                        .cashierShifts(shifts.shiftRows())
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
}
