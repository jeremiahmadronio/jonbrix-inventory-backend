package com.jonbrix.inventory.purchasing.dto;

import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class OrdersKpiResponse {
    private long totalOrders;
    private long pendingOrders;
    private long receivedOrders;
    private long supplierReturns;
    private long customerReturns;
}
