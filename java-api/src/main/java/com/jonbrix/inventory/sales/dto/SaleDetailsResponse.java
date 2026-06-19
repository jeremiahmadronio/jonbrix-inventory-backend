package com.jonbrix.inventory.sales.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SaleDetailsResponse {

    private Long invoiceId;
    private String invoiceCode;
    private LocalDate invoiceDate;
    private OffsetDateTime createdAt;
    private String status;
    private String cashierName;
    private String customerName;
    private String terminalName;
    private BigDecimal subtotal;
    private BigDecimal taxAmount;
    private BigDecimal serviceCharge;
    private BigDecimal totalAmount;
    private String voidReason;
    private OffsetDateTime voidedAt;
    private List<ItemDto> items;
    private List<PaymentDto> payments;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ItemDto {
        private Long soldItemId;
        private Long productId;
        private String sku;
        private String productName;
        @JsonProperty("isService")
        private boolean isService;
        private String mechanicName;
        private int quantity;
        private BigDecimal unitPrice;
        private BigDecimal lineTotal;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class PaymentDto {
        private Long paymentId;
        private String paymentMethod;
        private String paymentStatus;
        private BigDecimal amountPaid;
        private BigDecimal cashReceived;
        private OffsetDateTime paidAt;
    }
}
