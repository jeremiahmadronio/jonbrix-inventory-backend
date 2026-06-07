package com.jonbrix.inventory.shared.enums;

public enum RecordStatus {
    ACTIVE("Active"),
    INACTIVE("Inactive");

    private final String value;

    RecordStatus(String value) {
        this.value = value;
    }

    public String getValue() {
        return value;
    }
}
