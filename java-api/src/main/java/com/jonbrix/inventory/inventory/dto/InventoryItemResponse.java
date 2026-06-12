package com.jonbrix.inventory.inventory.dto;

import lombok.Builder;
import lombok.Getter;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

@Getter
@Builder
public class InventoryItemResponse {
    private Long inventoryId;
    private Long productId;
    private String sku;
    private String productName;
    private Long categoryId;
    private String categoryName;
    private String specificCategoryName;
    private String supplierName;
    private String unitOfMeasurement;
    private BigDecimal unitPrice;
    private BigDecimal posPrice;
    private Integer quantity;
    private Integer expected;
    private Integer actual;
    private Integer reorderLevel;
    private String stockStatus;
    private OffsetDateTime updatedAt;
}
