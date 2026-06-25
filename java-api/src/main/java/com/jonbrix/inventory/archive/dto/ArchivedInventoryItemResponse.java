package com.jonbrix.inventory.archive.dto;

import lombok.Builder;
import lombok.Getter;

import java.time.LocalDate;
import java.time.OffsetDateTime;

@Getter
@Builder
public class ArchivedInventoryItemResponse {
    private Long inventoryId;
    private Long productId;
    private String productName;
    private String sku;
    private String categoryName;
    private String supplierName;
    private Integer quantity;
    private String unitOfMeasurement;
    private String status;
    private OffsetDateTime updatedAt;
    private OffsetDateTime deletedAt;
    private Long daysRemaining;
    private LocalDate scheduledDeleteDate;
}
