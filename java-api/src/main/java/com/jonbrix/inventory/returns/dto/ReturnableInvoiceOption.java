package com.jonbrix.inventory.returns.dto;

import lombok.Builder;
import lombok.Getter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

@Getter
@Builder
public class ReturnableInvoiceOption {
    private Long invoiceId;
    private String invoiceNumber;
    private LocalDate invoiceDate;
    private List<SoldLine> items;

    @Getter
    @Builder
    public static class SoldLine {
        private Long productId;
        private String sku;
        private String productName;
        private String unitOfMeasurement;
        private int quantity;
        private BigDecimal unitPrice;
    }
}
