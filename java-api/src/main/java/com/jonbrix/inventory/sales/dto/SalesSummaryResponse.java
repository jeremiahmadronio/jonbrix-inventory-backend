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
public class SalesSummaryResponse {

    private BigDecimal totalRevenue;
    private long totalTransactions;
    private BigDecimal totalProfit;
    private long completedSales;
    private long refundedSales;
}
