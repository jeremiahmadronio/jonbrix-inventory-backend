package com.jonbrix.inventory.inventory.dto;

import lombok.Builder;
import lombok.Getter;

import java.time.OffsetDateTime;

@Getter
@Builder
public class InventoryStockEventDto {
    private Long eventId;
    private String eventType;
    private Integer quantityBefore;
    private Integer quantityAfter;
    private Integer actualBefore;
    private Integer actualAfter;
    private String referenceType;
    private String referenceId;
    private String reason;
    private String createdByName;
    private OffsetDateTime createdAt;
}
