package com.jonbrix.inventory.sales.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;

@Data
public class StartShiftRequest {

    @NotNull(message = "Starting cash is required.")
    @DecimalMin(value = "0.00", message = "Starting cash cannot be negative.")
    private BigDecimal startingCash;

    @Size(max = 300, message = "Shift notes must be at most 300 characters.")
    private String shiftNotes;
}
