package com.jonbrix.inventory.shared.enums;

public enum PaymentMethod {
    CASH("Cash"),
    GCASH("GCash"),
    CARD("Card"),
    BANK_TRANSFER("Bank Transfer");

    private final String value;

    PaymentMethod(String value) {
        this.value = value;
    }

    public String getValue() {
        return value;
    }
}
