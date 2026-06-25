package com.jonbrix.inventory.archive.dto;

import lombok.Builder;
import lombok.Getter;

import java.time.LocalDate;
import java.time.OffsetDateTime;

@Getter
@Builder
public class ArchivedSupplierReturnItemResponse {
    private Long returnId;
    private String returnCode;
    private String supplierName;
    private Integer totalItems;
    private String reason;
    private String status;
    private OffsetDateTime createdAt;
    private OffsetDateTime deletedAt;
    private Long daysRemaining;
    private LocalDate scheduledDeleteDate;
}
