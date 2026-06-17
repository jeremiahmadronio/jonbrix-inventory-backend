package com.jonbrix.inventory.sales.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

@Data
public class PosCheckoutRequest {

    @Size(max = 120, message = "Customer name must be at most 120 characters.")
    private String customerName;

    @Size(max = 30, message = "Contact number is too long.")
    private String contactNumber;

    @NotBlank(message = "Payment method is required.")
    private String paymentMethod;

    @NotNull(message = "Amount tendered is required.")
    @DecimalMin(value = "0.00", message = "Amount tendered cannot be negative.")
    private BigDecimal amountTendered;

    @DecimalMin(value = "0.00", message = "Tax rate cannot be negative.")
    private BigDecimal taxRate;

    @NotEmpty(message = "Cart must contain at least one item.")
    @Valid
    private List<CheckoutItem> items;

    @Data
    public static class CheckoutItem {

        @NotNull(message = "Product ID is required.")
        private Long productId;

        @NotNull(message = "Quantity is required.")
        @Min(value = 1, message = "Quantity must be at least 1.")
        private Integer quantity;

        private BigDecimal customPrice;

        private Long mechanicId;
    }
}
