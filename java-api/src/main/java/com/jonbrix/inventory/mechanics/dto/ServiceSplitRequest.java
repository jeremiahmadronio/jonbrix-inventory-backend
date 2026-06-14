package com.jonbrix.inventory.mechanics.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class ServiceSplitRequest {

    @NotNull(message = "Mechanic share percentage is required.")
    @Min(value = 0, message = "Mechanic share must be at least 0%.")
    @Max(value = 100, message = "Mechanic share cannot exceed 100%.")
    private Integer mechanicSharePercent;
}
