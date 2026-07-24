package com.jonbrix.inventory.catalog.dto;

import lombok.Builder;
import lombok.Getter;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/** A single entry in a product's price-change history. */
@Getter
@Builder
public class ProductPriceHistoryDto {
    private Long historyId;
    private BigDecimal oldPrice;
    private BigDecimal newPrice;
    private String changedByName;
    private OffsetDateTime changedAt;
}
