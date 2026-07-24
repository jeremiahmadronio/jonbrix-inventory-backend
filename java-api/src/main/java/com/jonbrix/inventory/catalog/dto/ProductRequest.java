package com.jonbrix.inventory.catalog.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

/** Validated payload for creating or updating a product. */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class ProductRequest {

    @NotBlank(message = "Product name is required")
    @Size(max = 120, message = "Product name must not exceed 120 characters")
    private String productName;

    @NotNull(message = "Category is required")
    private Long categoryId;

    private Long specificCategoryId;

    @NotNull(message = "Supplier is required")
    private Long supplierId;

    @Size(max = 30, message = "Unit of measurement must not exceed 30 characters")
    private String unitOfMeasurement;

    @Size(max = 30, message = "Status must not exceed 30 characters")
    private String status;

    @NotNull(message = "Unit cost is required")
    @DecimalMin(value = "0.00", message = "Unit cost must be 0 or greater")
    private BigDecimal unitPrice;

    @NotNull(message = "Retail price is required")
    @DecimalMin(value = "0.00", message = "Retail price must be 0 or greater")
    private BigDecimal posPrice;

    @Min(value = 0, message = "Initial stock must be 0 or greater")
    private Integer initialStock;

    private Boolean isService;
}
