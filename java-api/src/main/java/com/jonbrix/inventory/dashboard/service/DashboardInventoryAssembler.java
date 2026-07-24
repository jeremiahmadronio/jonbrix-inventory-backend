package com.jonbrix.inventory.dashboard.service;

import com.jonbrix.inventory.dashboard.dto.DashboardOverviewResponse;
import com.jonbrix.inventory.inventory.model.Inventory;
import com.jonbrix.inventory.inventory.repository.InventoryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Builds the inventory side of the dashboard overview: active product count,
 * low/out-of-stock counts, and the top stock-alert items to surface.
 */
@Component
@RequiredArgsConstructor
class DashboardInventoryAssembler {

    private static final int STOCK_ALERT_LIMIT = 5;

    private final InventoryRepository inventoryRepository;

    /** The inventory-derived figures consumed by the dashboard overview. */
    record Section(
            long totalProducts,
            long lowStockCount,
            long outOfStockCount,
            List<DashboardOverviewResponse.StockAlertItem> stockAlerts
    ) {
    }

    Section assemble() {
        long totalProducts = inventoryRepository.countAllActiveItems();
        long lowStockCount = inventoryRepository.countLowStockItems();
        long outOfStockCount = inventoryRepository.countOutOfStockItems();

        List<DashboardOverviewResponse.StockAlertItem> stockAlerts = inventoryRepository
                .findLowOrOutOfStockItems(PageRequest.of(0, STOCK_ALERT_LIMIT))
                .stream()
                .map(this::toStockAlert)
                .toList();

        return new Section(totalProducts, lowStockCount, outOfStockCount, stockAlerts);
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
}
