package com.jonbrix.inventory.shared.enums;

public enum PaymentStatus {
    PAID("Paid"),
    PARTIAL("Partial"),
    UNPAID("Unpaid"),
    FAILED("Failed"),
    VOIDED("Voided");

    private final String value;

    PaymentStatus(String value) {
        this.value = value;
    }

    public String getValue() {
        return value;
    }
}
