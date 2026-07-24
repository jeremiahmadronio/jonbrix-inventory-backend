package com.jonbrix.inventory.catalog.dto;

import lombok.Builder;
import lombok.Getter;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * Full product detail payload: catalog attributes, stock levels, and a page of
 * the product's price-change history.
 */
@Getter
@Builder
public class ProductDetailsResponse {
    private Long productId;
    private String sku;
    private String productName;
    private Long categoryId;
    private String categoryName;
    private Long specificCategoryId;
    private String specificCategoryName;
    private Long supplierId;
    private String supplierName;
    private BigDecimal unitPrice;
    private BigDecimal posPrice;
    private String unitOfMeasurement;
    private Boolean isService;
    private String status;
    private Integer stockQuantity;
    private Integer reorderLevel;
    private OffsetDateTime createdAt;
    private List<ProductPriceHistoryDto> priceHistory;
    private int historyPage;
    private int historySize;
    private long historyTotalItems;
    private int historyTotalPages;
}
