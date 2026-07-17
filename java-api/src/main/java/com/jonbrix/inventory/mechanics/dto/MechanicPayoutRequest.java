package com.jonbrix.inventory.mechanics.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MechanicPayoutRequest {

    @NotNull(message = "Payout amount is required.")
    @DecimalMin(value = "0.01", message = "Payout amount must be greater than 0.")
    private BigDecimal amount;

    @Size(max = 500, message = "Notes must be at most 500 characters.")
    private String notes;
}
