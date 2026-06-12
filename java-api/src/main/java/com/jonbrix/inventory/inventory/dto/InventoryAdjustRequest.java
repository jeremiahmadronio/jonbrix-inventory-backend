package com.jonbrix.inventory.inventory.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class InventoryAdjustRequest {

    /** NONE, RESTOCK, DEDUCT, or SET_ACTUAL */
    private String adjustmentType;

    @Min(value = 0, message = "Quantity must be 0 or greater")
    private Integer quantity;

    @NotNull(message = "Reorder level is required")
    @Min(value = 0, message = "Reorder level must be 0 or greater")
    private Integer reorderLevel;

    @Size(max = 200, message = "Reason must not exceed 200 characters")
    private String reason;
}
