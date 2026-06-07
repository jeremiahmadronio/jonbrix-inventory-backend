package com.jonbrix.inventory.shared.enums;

public enum PayoutStatus {
    UNPAID("Unpaid"),
    PAID("Paid");

    private final String value;

    PayoutStatus(String value) {
        this.value = value;
    }

    public String getValue() {
        return value;
    }
}
