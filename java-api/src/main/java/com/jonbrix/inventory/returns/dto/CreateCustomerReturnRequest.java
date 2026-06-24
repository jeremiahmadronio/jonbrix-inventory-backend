package com.jonbrix.inventory.returns.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.util.List;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class CreateCustomerReturnRequest {

    @NotNull(message = "Sales invoice is required")
    private Long invoiceId;

    @NotBlank(message = "Return type is required")
    @Size(max = 50, message = "Return type must not exceed 50 characters")
    private String returnType;

    @NotBlank(message = "Reason is required")
    @Size(max = 300, message = "Reason must not exceed 300 characters")
    private String reason;

    @NotNull(message = "Refund amount is required")
    @DecimalMin(value = "0.00", message = "Refund amount must be 0 or greater")
    private BigDecimal refundAmount;

    private Boolean autoApprove;

    @NotEmpty(message = "Add at least one item to return")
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

        private Boolean isDefective;
        private Boolean isDamaged;
    }
}
