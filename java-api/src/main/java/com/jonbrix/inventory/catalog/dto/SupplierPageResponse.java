package com.jonbrix.inventory.catalog.dto;

import lombok.Builder;
import lombok.Getter;

import java.util.List;

@Getter
@Builder
public class SupplierPageResponse {
    private List<SupplierResponse> items;
    private int page;
    private int size;
    private long totalItems;
    private int totalPages;
    private Summary summary;

    @Getter
    @Builder
    public static class Summary {
        private long totalSuppliers;
        private long activeSuppliers;
        private long inactiveSuppliers;
        private long totalLinkedProducts;
    }
}
