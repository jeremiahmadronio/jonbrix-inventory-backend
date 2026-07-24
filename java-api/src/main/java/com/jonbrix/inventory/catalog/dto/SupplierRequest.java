package com.jonbrix.inventory.catalog.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Validated payload for creating or updating a supplier. */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class SupplierRequest {

    @NotBlank(message = "Supplier name is required")
    @Size(max = 100, message = "Supplier name must not exceed 100 characters")
    private String supplierName;

    @Size(max = 255, message = "Address must not exceed 255 characters")
    private String address;

    @Email(message = "Enter a valid email address")
    @Size(max = 120, message = "Email must not exceed 120 characters")
    private String email;

    @Size(max = 11, message = "Contact number must not exceed 11 digits")
    private String contactNumber;

    @Size(max = 30, message = "Status must not exceed 30 characters")
    private String status;
}
