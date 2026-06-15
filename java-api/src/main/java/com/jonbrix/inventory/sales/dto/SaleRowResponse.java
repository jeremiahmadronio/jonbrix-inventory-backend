package com.jonbrix.inventory.sales.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SaleRowResponse {

    private Long invoiceId;
    private String invoiceCode;
    private LocalDate invoiceDate;
    private OffsetDateTime createdAt;
    private String cashierName;
    private String customerName;
    private int totalItems;
    private String paymentMethod;
    private BigDecimal totalAmount;
    private String status;
}
