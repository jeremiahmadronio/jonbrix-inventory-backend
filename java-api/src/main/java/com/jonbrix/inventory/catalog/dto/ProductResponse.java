package com.jonbrix.inventory.catalog.dto;

import lombok.Builder;
import lombok.Getter;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/** Product summary returned in list and create/update responses. */
@Getter
@Builder
public class ProductResponse {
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
}
