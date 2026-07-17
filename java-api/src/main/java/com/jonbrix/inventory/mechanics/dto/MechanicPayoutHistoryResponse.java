package com.jonbrix.inventory.mechanics.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MechanicPayoutHistoryResponse {
    private Long mechanicId;
    private String mechanicName;
    private BigDecimal totalEarnings;
    private BigDecimal totalPaidOut;
    private BigDecimal remainingBalance;
    private List<MechanicPayoutResponse> payouts;
}
