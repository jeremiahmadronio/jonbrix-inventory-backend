package com.jonbrix.inventory.shared.notification.model;

/**
 * Canonical values stored in {@code notifications.type}. Kept as plain string
 * constants so the persisted value, the API payload and the frontend mapping
 * all agree without an extra enum-to-string layer.
 */
public final class NotificationType {

    public static final String LOW_STOCK = "LOW_STOCK";
    public static final String PURCHASE_ORDER = "PURCHASE_ORDER";
    public static final String NEW_USER = "NEW_USER";
    public static final String DAILY_SALES = "DAILY_SALES";
    public static final String STOCK_ADJUSTMENT = "STOCK_ADJUSTMENT";

    private NotificationType() {
    }
}
