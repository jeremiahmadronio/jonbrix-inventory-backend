package com.jonbrix.inventory.shared.enums;

public enum ReturnStatus {
    PENDING("Pending"),
    APPROVED("Approved"),
    REJECTED("Rejected");

    private final String value;

    ReturnStatus(String value) {
        this.value = value;
    }

    public String getValue() {
        return value;
    }
}
