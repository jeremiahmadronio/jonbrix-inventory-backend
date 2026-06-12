package com.jonbrix.inventory.inventory.dto;

import lombok.Builder;
import lombok.Getter;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

@Getter
@Builder
public class InventoryDetailsResponse {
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
    private List<InventoryStockEventDto> events;
    private int eventPage;
    private int eventSize;
    private long eventTotalItems;
    private int eventTotalPages;
}
