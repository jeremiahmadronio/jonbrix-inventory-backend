package com.jonbrix.inventory.mechanics.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ServiceItemResponse {

    private Long serviceId;
    private String sku;
    private String serviceName;
    private BigDecimal defaultFee;
    private String status;
    private OffsetDateTime createdAt;
}
