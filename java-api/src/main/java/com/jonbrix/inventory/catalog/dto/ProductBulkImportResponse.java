package com.jonbrix.inventory.catalog.dto;

import lombok.Builder;
import lombok.Getter;

import java.util.List;

/**
 * Result of a CSV bulk product import: the row count processed, how many were
 * imported, and any per-row validation errors. On any error nothing is saved.
 */
@Getter
@Builder
public class ProductBulkImportResponse {
    private int totalRows;
    private int importedCount;
    private int failedCount;
    private List<RowError> errors;

    /** A single validation failure: the offending row, column, and reason. */
    @Getter
    @Builder
    public static class RowError {
        private int rowNumber;
        private String column;
        private String productName;
        private String reason;
    }
}
