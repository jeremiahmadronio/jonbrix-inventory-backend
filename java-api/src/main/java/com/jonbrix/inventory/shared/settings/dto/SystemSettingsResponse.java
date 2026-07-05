package com.jonbrix.inventory.shared.settings.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SystemSettingsResponse {

    // Store & General
    private String storeName;
    private String storeAddress;
    private String storePhone;
    private String timezone;

    // POS & Checkout
    private Double taxRate;
    private String receiptFooter;
    private Boolean autoPrintReceipt;
    private Boolean warnLowStockPos;

    // Notifications
    private Boolean notifyLowStock;
    private Boolean notifyOrders;
    private Boolean notifyReturns;
    private Boolean notifySecurity;

    // Security
    private Integer sessionTimeoutMinutes;
    private Boolean singleSession;
    private Boolean enforceStrongPassword;
}
