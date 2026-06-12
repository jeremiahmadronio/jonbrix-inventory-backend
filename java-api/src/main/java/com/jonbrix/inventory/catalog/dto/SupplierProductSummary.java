package com.jonbrix.inventory.catalog.dto;

import lombok.Builder;
import lombok.Getter;

import java.math.BigDecimal;

@Getter
@Builder
public class SupplierProductSummary {
    private Long productId;
    private String sku;
    private String productName;
    private String categoryName;
    private String specificCategoryName;
    private BigDecimal unitPrice;
    private BigDecimal posPrice;
    private String unitOfMeasurement;
    private String status;
}
