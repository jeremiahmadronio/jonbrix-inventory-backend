package com.jonbrix.inventory.returns.dto;

import lombok.Builder;
import lombok.Getter;

import java.time.OffsetDateTime;
import java.util.List;

@Getter
@Builder
public class SupplierReturnDetailsResponse {
    private Long returnId;
    private String returnCode;
    private Long supplierId;
    private String supplierName;
    private String status;
    private String reason;
    private boolean bypassInventory;
    private String approvedByName;
    private OffsetDateTime createdAt;
    private OffsetDateTime resolvedAt;
    private int totalItems;
    private List<ItemDto> items;

    @Getter
    @Builder
    public static class ItemDto {
        private Long itemId;
        private Long productId;
        private String sku;
        private String productName;
        private String unitOfMeasurement;
        private int quantity;
    }
}
