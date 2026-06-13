package com.jonbrix.inventory.purchasing.dto;

import lombok.Builder;
import lombok.Getter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

@Getter
@Builder
public class PurchaseOrderDetailsResponse {
    private Long orderId;
    private String orderCode;
    private Long supplierId;
    private String supplierName;
    private String status;
    private LocalDate expectedDelivery;
    private String notes;
    private String createdByName;
    private OffsetDateTime createdAt;
    private String voidedByName;
    private OffsetDateTime voidedAt;
    private String voidReason;
    private int totalItems;
    private int totalBaseUnits;
    private BigDecimal totalAmount;
    private List<PurchaseOrderItemResponse> items;
}
