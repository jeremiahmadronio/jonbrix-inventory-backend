package com.jonbrix.inventory.purchasing.dto;

import lombok.Builder;
import lombok.Getter;

import java.math.BigDecimal;

@Getter
@Builder
public class PurchaseOrderItemResponse {
    private Long itemId;
    private Long productId;
    private String sku;
    private String productName;
    private String unitOfMeasurement;
    private int quantity;
    private String purchaseUnit;
    private int conversionRate;
    private int totalBaseUnits;
    private BigDecimal unitPrice;
    private BigDecimal lineTotal;
}
