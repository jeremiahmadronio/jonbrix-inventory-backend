package com.jonbrix.inventory.inventory.dto;

import lombok.Builder;
import lombok.Getter;

import java.util.List;

@Getter
@Builder
public class InventoryPageResponse {
    private List<InventoryItemResponse> items;
    private int page;
    private int size;
    private long totalItems;
    private int totalPages;
    private Summary summary;

    @Getter
    @Builder
    public static class Summary {
        private long totalItems;
        private long normalStock;
        private long lowStock;
        private long outOfStock;
    }
}
