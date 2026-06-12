package com.jonbrix.inventory.purchasing.dto;

import lombok.Builder;
import lombok.Getter;

import java.time.OffsetDateTime;

@Getter
@Builder
public class SupplierReturnRowResponse {
    private Long returnId;
    private String returnCode;
    private Long supplierId;
    private String supplierName;
    private int totalItems;
    private String reason;
    private String status;
    private OffsetDateTime createdAt;
}
