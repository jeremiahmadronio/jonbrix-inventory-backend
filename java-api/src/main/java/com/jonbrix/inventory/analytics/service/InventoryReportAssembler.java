package com.jonbrix.inventory.analytics.service;

import com.jonbrix.inventory.analytics.dto.ReportsOverviewResponse;
import com.jonbrix.inventory.catalog.model.Product;
import com.jonbrix.inventory.inventory.model.Inventory;
import com.jonbrix.inventory.inventory.repository.InventoryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Builds the inventory side of the reports overview: stock-health counts,
 * retail valuation, the inventory table, and the per-category valuation rows.
 *
 * <p>Only active (non-deleted, non-purged, non-archived) inventory of
 * non-service products is considered.
 */
@Component
@RequiredArgsConstructor
class InventoryReportAssembler {

    private final InventoryRepository inventoryRepository;

    /** The inventory-derived figures consumed by the reports overview. */
    record Section(
            BigDecimal inventoryRetailValue,
            long activeProductsCount,
            ReportsOverviewResponse.StockHealthSummary stockHealth,
            List<ReportsOverviewResponse.InventoryRow> inventoryRows,
            List<ReportsOverviewResponse.ProductCategoryRow> productCategoryRows
    ) {
    }

    Section assemble() {
        // Active Inventory & Product/Category Valuation
        // (strictly excluding deleted, purged, archived, and services)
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
                .normalPct(ReportSupport.percentOf(normalCount, activeProductsCount))
                .lowCount(lowCount)
                .lowPct(ReportSupport.percentOf(lowCount, activeProductsCount))
                .outCount(outCount)
                .outPct(ReportSupport.percentOf(outCount, activeProductsCount))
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

        return new Section(
                inventoryRetailValue,
                activeProductsCount,
                stockHealth,
                inventoryRows,
                productCategoryRows
        );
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
}
