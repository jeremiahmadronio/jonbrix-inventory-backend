package com.jonbrix.inventory.returns.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.List;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class CreateSupplierReturnRequest {

    @NotNull(message = "Supplier is required")
    private Long supplierId;

    @NotBlank(message = "Return reason is required")
    @Size(max = 300, message = "Reason must not exceed 300 characters")
    private String reason;

    private Boolean bypassInventory;

    @NotEmpty(message = "Add at least one product to return")
    @Size(max = 100, message = "Limited to 100 items per return")
    @Valid
    private List<ItemRequest> items;

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ItemRequest {
        @NotNull(message = "Product is required")
        private Long productId;

        @NotNull(message = "Quantity is required")
        @Min(value = 1, message = "Quantity must be at least 1")
        private Integer quantity;
    }
}
