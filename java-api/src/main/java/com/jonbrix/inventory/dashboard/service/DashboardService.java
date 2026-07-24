package com.jonbrix.inventory.dashboard.service;

import com.jonbrix.inventory.dashboard.dto.DashboardOverviewResponse;
import com.jonbrix.inventory.mechanics.repository.MechanicRepository;
import com.jonbrix.inventory.purchasing.repository.PurchaseOrderRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Assembles the dashboard overview by delegating each section to its dedicated
 * assembler (sales, inventory, activity) and adding the remaining KPI counts
 * (pending purchase orders, active mechanics).
 */
@Service
@RequiredArgsConstructor
public class DashboardService {

    private final DashboardSalesAssembler salesAssembler;
    private final DashboardInventoryAssembler inventoryAssembler;
    private final DashboardActivityAssembler activityAssembler;
    private final PurchaseOrderRepository purchaseOrderRepository;
    private final MechanicRepository mechanicRepository;

    /** Returns the combined dashboard overview payload for the landing page. */
    @Transactional(readOnly = true)
    public DashboardOverviewResponse getOverview() {
        DashboardSalesAssembler.Section sales = salesAssembler.assemble();
        DashboardInventoryAssembler.Section inventory = inventoryAssembler.assemble();
        DashboardActivityAssembler.Section activity = activityAssembler.assemble();

        long pendingOrders = purchaseOrderRepository.countByStatusNonDeleted("Pending");
        long activeMechanics = mechanicRepository.countActive();

        return DashboardOverviewResponse.builder()
                .todaySalesRevenue(sales.todayRevenue())
                .todayTransactions(sales.todayTransactions())
                .totalRevenue(sales.totalRevenue())
                .totalProducts(inventory.totalProducts())
                .lowStockCount(inventory.lowStockCount())
                .outOfStockCount(inventory.outOfStockCount())
                .pendingOrdersCount(pendingOrders)
                .activeMechanicsCount(activeMechanics)
                .dateRangeLabel(sales.dateRangeLabel())
                .last15DaysSales(sales.chartPoints())
                .stockAlerts(inventory.stockAlerts())
                .recentActivities(activity.recentActivities())
                .topSellingProducts(sales.topSellingProducts())
                .build();
    }
}
