package com.jonbrix.inventory.catalog.dto;

import lombok.Builder;
import lombok.Getter;

import java.util.List;

@Getter
@Builder
public class ProductBulkImportResponse {
    private int totalRows;
    private int importedCount;
    private int failedCount;
    private List<RowError> errors;

    @Getter
    @Builder
    public static class RowError {
        private int rowNumber;
        private String column;
        private String productName;
        private String reason;
    }
}
