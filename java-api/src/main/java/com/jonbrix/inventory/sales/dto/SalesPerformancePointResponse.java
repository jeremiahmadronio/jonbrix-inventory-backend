package com.jonbrix.inventory.sales.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SalesPerformancePointResponse {

    private String label;
    private BigDecimal revenue;
    private long transactions;
}
