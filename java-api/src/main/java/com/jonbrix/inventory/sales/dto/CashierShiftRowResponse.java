package com.jonbrix.inventory.sales.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CashierShiftRowResponse {

    private Long shiftId;
    private String cashierName;
    private BigDecimal startingCash;
    private BigDecimal cashSales;
    private BigDecimal totalExpected;
    private BigDecimal actualCount;
    private String shiftNotes;
    private String status;
    private OffsetDateTime openedAt;
    private OffsetDateTime closedAt;
}
