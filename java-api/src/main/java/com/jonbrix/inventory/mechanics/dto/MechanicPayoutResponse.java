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
public class MechanicPayoutResponse {
    private Long payoutId;
    private Long mechanicId;
    private String mechanicName;
    private BigDecimal amount;
    private String notes;
    private String processedByName;
    private OffsetDateTime payoutDate;
}
