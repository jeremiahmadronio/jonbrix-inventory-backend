package com.jonbrix.inventory.catalog.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.OffsetDateTime;

/** Supplier summary returned in list and create/update responses. */
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SupplierResponse {

    private Long supplierId;
    private String supplierName;
    private String address;
    private String email;
    private String contactNumber;
    private String status;
    private long productCount;
    private OffsetDateTime createdAt;
}
