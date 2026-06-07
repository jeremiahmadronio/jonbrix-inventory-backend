package com.jonbrix.inventory.shared.enums;

public enum PurchaseOrderStatus {
    PENDING("Pending"),
    PARTIAL("Partial"),
    RECEIVED("Received"),
    VOIDED("Voided"),
    CANCELLED("Cancelled");

    private final String value;

    PurchaseOrderStatus(String value) {
        this.value = value;
    }

    public String getValue() {
        return value;
    }
}
