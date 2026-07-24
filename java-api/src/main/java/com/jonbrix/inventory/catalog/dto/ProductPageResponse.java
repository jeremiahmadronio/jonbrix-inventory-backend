package com.jonbrix.inventory.catalog.dto;

import lombok.Builder;
import lombok.Getter;

import java.util.List;

/** A page of product summaries with pagination metadata. */
@Getter
@Builder
public class ProductPageResponse {
    private List<ProductResponse> items;
    private int page;
    private int size;
    private long totalItems;
    private int totalPages;
}
