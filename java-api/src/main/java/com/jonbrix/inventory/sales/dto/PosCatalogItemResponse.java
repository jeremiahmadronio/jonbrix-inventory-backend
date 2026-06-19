package com.jonbrix.inventory.sales.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PosCatalogItemResponse {

    private Long productId;
    private String sku;
    private String productName;
    private Long categoryId;
    private String categoryName;
    private Long supplierId;
    private String supplierName;
    private String unitOfMeasurement;
    private int stockQuantity;
    private BigDecimal posPrice;

    @JsonProperty("isService")
    private boolean isService;
}
