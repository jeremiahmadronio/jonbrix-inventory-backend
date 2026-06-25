package com.jonbrix.inventory.archive.dto;

import lombok.Builder;
import lombok.Getter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;

@Getter
@Builder
public class ArchivedProductItemResponse {
    private Long productId;
    private String sku;
    private String productName;
    private String categoryName;
    private String supplierName;
    private BigDecimal unitPrice;
    private BigDecimal posPrice;
    private String unitOfMeasurement;
    private String status;
    private OffsetDateTime createdAt;
    private OffsetDateTime deletedAt;
    private Long daysRemaining;
    private LocalDate scheduledDeleteDate;
}
