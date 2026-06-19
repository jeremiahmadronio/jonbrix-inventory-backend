package com.jonbrix.inventory.mechanics.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;

@Data
public class ServiceItemRequest {

    @NotBlank(message = "Service name is required.")
    @Size(max = 80, message = "Service name must be at most 80 characters.")
    private String serviceName;

    @NotNull(message = "Default service fee is required.")
    @DecimalMin(value = "0.00", message = "Service fee cannot be negative.")
    private BigDecimal defaultFee;

    @NotBlank(message = "Status is required.")
    private String status;
}
