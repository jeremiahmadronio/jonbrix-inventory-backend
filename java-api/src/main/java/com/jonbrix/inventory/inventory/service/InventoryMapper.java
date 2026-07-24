package com.jonbrix.inventory.inventory.service;

import com.jonbrix.inventory.catalog.model.Product;
import com.jonbrix.inventory.inventory.dto.InventoryItemResponse;
import com.jonbrix.inventory.inventory.model.Inventory;
import org.springframework.stereotype.Component;

/**
 * Maps {@link Inventory} entities to their API response shapes and derives the
 * stock-status label, so the query and adjustment services present data the
 * same way.
 */
@Component
class InventoryMapper {

    /** Builds the list/detail item payload for an inventory row. */
    InventoryItemResponse toItemResponse(Inventory inv) {
        Product p = inv.getProduct();
        return InventoryItemResponse.builder()
                .inventoryId(inv.getInventoryId())
                .productId(p.getProductId())
                .sku(p.getSku())
                .productName(p.getProductName())
                .categoryId(p.getCategory().getCategoryId())
                .categoryName(p.getCategory().getCategoryName())
                .specificCategoryName(p.getSpecificCategory() != null ? p.getSpecificCategory().getName() : null)
                .supplierName(p.getSupplier() != null ? p.getSupplier().getSupplierName() : null)
                .unitOfMeasurement(p.getUnitOfMeasurement())
                .unitPrice(p.getUnitPrice())
                .posPrice(p.getPosPrice())
                .quantity(inv.getQuantity())
                .expected(inv.getExpected())
                .actual(inv.getActual())
                .reorderLevel(inv.getReorderLevel())
                .stockStatus(computeStockStatus(inv.getQuantity(), inv.getReorderLevel()))
                .updatedAt(inv.getUpdatedAt())
                .build();
    }

    /** Labels a stock level relative to its reorder threshold. */
    String computeStockStatus(int quantity, int reorderLevel) {
        if (quantity <= 0) {
            return "Out of Stock";
        }
        if (quantity <= reorderLevel) {
            return "Low Stock";
        }
        return "Normal Stock";
    }
}
