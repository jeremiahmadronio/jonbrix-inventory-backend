package com.jonbrix.inventory.archive.dto;

import lombok.Builder;
import lombok.Getter;

import java.time.LocalDate;
import java.time.OffsetDateTime;

@Getter
@Builder
public class ArchivedSupplierItemResponse {
    private Long supplierId;
    private String supplierName;
    private String contactNumber;
    private String email;
    private String address;
    private String status;
    private OffsetDateTime createdAt;
    private OffsetDateTime deletedAt;
    private Long daysRemaining;
    private LocalDate scheduledDeleteDate;
}
