package com.jonbrix.inventory.purchasing.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class VoidPurchaseOrderRequest {

    @NotBlank(message = "Void reason is required")
    @Size(max = 300, message = "Void reason must not exceed 300 characters")
    private String reason;
}
