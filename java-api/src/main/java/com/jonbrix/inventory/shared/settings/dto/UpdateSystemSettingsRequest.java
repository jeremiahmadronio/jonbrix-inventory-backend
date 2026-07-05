package com.jonbrix.inventory.shared.settings.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class UpdateSystemSettingsRequest {

    // Store & General
    @Size(max = 180, message = "Store name must not exceed 180 characters")
    private String storeName;

    @Size(max = 350, message = "Store address must not exceed 350 characters")
    private String storeAddress;

    @Size(max = 60, message = "Contact number must not exceed 60 characters")
    private String storePhone;

    @Size(max = 60, message = "Timezone must not exceed 60 characters")
    private String timezone;

    // POS & Checkout
    @DecimalMin(value = "0.0", message = "Tax rate must be at least 0%")
    @DecimalMax(value = "100.0", message = "Tax rate must not exceed 100%")
    private Double taxRate;

    @Size(max = 250, message = "Receipt footer must not exceed 250 characters")
    private String receiptFooter;

    private Boolean autoPrintReceipt;
    private Boolean warnLowStockPos;

    // Notifications
    private Boolean notifyLowStock;
    private Boolean notifyOrders;
    private Boolean notifyReturns;
    private Boolean notifySecurity;

    // Security
    @Min(value = 0, message = "Session timeout must be 0 or greater")
    @Max(value = 1440, message = "Session timeout must not exceed 1440 minutes")
    private Integer sessionTimeoutMinutes;

    private Boolean singleSession;
    private Boolean enforceStrongPassword;
}
