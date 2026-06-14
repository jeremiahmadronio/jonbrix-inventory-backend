package com.jonbrix.inventory.mechanics.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class MechanicRequest {

    @NotBlank(message = "Mechanic name is required.")
    @Size(max = 80, message = "Mechanic name must be at most 80 characters.")
    private String fullName;

    @NotBlank(message = "Status is required.")
    private String status;
}
