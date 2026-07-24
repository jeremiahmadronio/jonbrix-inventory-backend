package com.jonbrix.inventory.catalog.dto;

import lombok.Builder;
import lombok.Getter;

import java.util.List;

/**
 * A page of supplier summaries with pagination metadata and aggregate counts
 * (total/active/inactive suppliers and linked products).
 */
@Getter
@Builder
public class SupplierPageResponse {
    private List<SupplierResponse> items;
    private int page;
    private int size;
    private long totalItems;
    private int totalPages;
    private Summary summary;

    /** Aggregate supplier counts shown alongside the page. */
    @Getter
    @Builder
    public static class Summary {
        private long totalSuppliers;
        private long activeSuppliers;
        private long inactiveSuppliers;
        private long totalLinkedProducts;
    }
}
