package com.jonbrix.inventory.mechanics.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MechanicSummaryResponse {

    private BigDecimal totalServiceRevenue;
    private BigDecimal mechanicPayouts;
    private BigDecimal storeRevenue;
    private long activeMechanics;
    private int mechanicSharePercent;
    private int storeSharePercent;
}
