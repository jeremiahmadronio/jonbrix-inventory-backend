package com.jonbrix.inventory.returns.dto;

import lombok.Builder;
import lombok.Getter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

@Getter
@Builder
public class CustomerReturnDetailsResponse {
    private Long returnId;
    private String rmaNumber;
    private Long invoiceId;
    private String invoiceNumber;
    private LocalDate returnDate;
    private String returnType;
    private String status;
    private String reason;
    private BigDecimal refundAmount;
    private OffsetDateTime createdAt;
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
        private boolean isDefective;
        private boolean isDamaged;
    }
}
