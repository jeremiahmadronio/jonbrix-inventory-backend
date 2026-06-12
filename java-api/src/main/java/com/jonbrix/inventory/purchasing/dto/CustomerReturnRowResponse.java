package com.jonbrix.inventory.purchasing.dto;

import lombok.Builder;
import lombok.Getter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;

@Getter
@Builder
public class CustomerReturnRowResponse {
    private Long returnId;
    private String rmaNumber;
    private String invoiceNumber;
    private LocalDate returnDate;
    private String returnType;
    private int totalItems;
    private BigDecimal refundAmount;
    private String status;
    private OffsetDateTime createdAt;
}
