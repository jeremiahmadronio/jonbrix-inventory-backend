package com.jonbrix.inventory.catalog.dto;

import lombok.Builder;
import lombok.Getter;

import java.time.OffsetDateTime;
import java.util.List;

@Getter
@Builder
public class SupplierDetailsResponse {
    private Long supplierId;
    private String supplierName;
    private String address;
    private String email;
    private String contactNumber;
    private String status;
    private long productCount;
    private OffsetDateTime createdAt;
    private List<SupplierProductSummary> products;
}
