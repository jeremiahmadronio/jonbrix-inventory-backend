package com.jonbrix.inventory.sales.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;

@Data
public class CloseShiftRequest {

    @NotNull(message = "Actual cash count is required.")
    @DecimalMin(value = "0.00", message = "Actual cash count cannot be negative.")
    private BigDecimal actualCount;

    @Size(max = 300, message = "Shift notes must be at most 300 characters.")
    private String shiftNotes;
}
