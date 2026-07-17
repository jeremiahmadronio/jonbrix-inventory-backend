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
public class MechanicListItemResponse {

    private Long mechanicId;
    private String fullName;
    private BigDecimal totalSales;
    private BigDecimal mechanicShare;
    private BigDecimal storeShare;
    private BigDecimal adjustment;
    private BigDecimal totalEarnings;
    private BigDecimal totalPaidOut;
    private BigDecimal remainingBalance;
    private String status;
}
