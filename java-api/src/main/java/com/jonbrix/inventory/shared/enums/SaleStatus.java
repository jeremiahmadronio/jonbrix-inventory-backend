package com.jonbrix.inventory.shared.enums;

public enum SaleStatus {
    COMPLETED("Completed"),
    VOIDED("Voided");

    private final String value;

    SaleStatus(String value) {
        this.value = value;
    }

    public String getValue() {
        return value;
    }
}
