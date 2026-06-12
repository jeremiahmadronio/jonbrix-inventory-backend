package com.jonbrix.inventory.purchasing.dto;

import lombok.Builder;
import lombok.Getter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;

@Getter
@Builder
public class PurchaseOrderRowResponse {
    private Long orderId;
    private String orderCode;
    private Long supplierId;
    private String supplierName;
    private OffsetDateTime createdAt;
    private LocalDate expectedDelivery;
    private int totalItems;
    private BigDecimal totalAmount;
    private String status;
}
