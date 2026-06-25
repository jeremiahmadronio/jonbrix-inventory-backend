package com.jonbrix.inventory.archive.dto;

import lombok.Builder;
import lombok.Getter;

import java.time.LocalDate;
import java.time.OffsetDateTime;

@Getter
@Builder
public class ArchivedOrderItemResponse {
    private Long orderId;
    private String orderCode;
    private String supplierName;
    private LocalDate expectedDelivery;
    private Integer totalItems;
    private String status;
    private OffsetDateTime createdAt;
    private OffsetDateTime deletedAt;
    private Long daysRemaining;
    private LocalDate scheduledDeleteDate;
}
