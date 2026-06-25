package com.jonbrix.inventory.archive.dto;

import lombok.Builder;
import lombok.Getter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;

@Getter
@Builder
public class ArchivedCustomerReturnItemResponse {
    private Long returnId;
    private String rmaNumber;
    private String invoiceNumber;
    private String returnType;
    private Integer totalItems;
    private BigDecimal refundAmount;
    private String status;
    private LocalDate returnDate;
    private OffsetDateTime createdAt;
    private OffsetDateTime deletedAt;
    private Long daysRemaining;
    private LocalDate scheduledDeleteDate;
}
