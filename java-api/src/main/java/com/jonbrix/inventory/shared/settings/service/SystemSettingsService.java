package com.jonbrix.inventory.shared.settings.service;

import com.jonbrix.inventory.shared.audit.service.AuditRecorder;
import com.jonbrix.inventory.shared.exception.ForbiddenException;
import com.jonbrix.inventory.shared.settings.dto.SystemSettingsResponse;
import com.jonbrix.inventory.shared.settings.dto.UpdateSystemSettingsRequest;
import com.jonbrix.inventory.shared.settings.model.SystemSetting;
import com.jonbrix.inventory.shared.settings.repository.SystemSettingRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.Map;

/**
 * Reads and writes the persisted system settings (store, POS, notifications and
 * security). Only the Root Administrator may update them, and each change is
 * audited through the shared {@link AuditRecorder}.
 */
@Service
@RequiredArgsConstructor
public class SystemSettingsService {

    public static final String KEY_STORE_NAME = "store.name";
    public static final String KEY_STORE_ADDRESS = "store.address";
    public static final String KEY_STORE_PHONE = "store.phone";
    public static final String KEY_TIMEZONE = "store.timezone";

    public static final String KEY_POS_TAX_RATE = "pos.tax_rate";
    public static final String KEY_POS_RECEIPT_FOOTER = "pos.receipt_footer";
    public static final String KEY_POS_AUTO_PRINT = "pos.auto_print_receipt";
    public static final String KEY_POS_WARN_LOW_STOCK = "pos.warn_low_stock";

    public static final String KEY_NOTIFY_LOW_STOCK = "notifications.low_stock";
    public static final String KEY_NOTIFY_ORDERS = "notifications.orders";
    public static final String KEY_NOTIFY_RETURNS = "notifications.returns";
    public static final String KEY_NOTIFY_SECURITY = "notifications.security";

    public static final String KEY_SECURITY_TIMEOUT = "security.session_timeout_minutes";
    public static final String KEY_SECURITY_SINGLE_SESSION = "security.single_session";
    public static final String KEY_SECURITY_STRONG_PASSWORD = "security.enforce_strong_password";

    private static final String DEFAULT_STORE_NAME = "JONBRIX Motorcycle Parts & Accessories";
    private static final String DEFAULT_STORE_ADDRESS = "Blk 77 Lot 68 Ascencion Ave., Greater Lagro, Quezon City";
    private static final String DEFAULT_STORE_PHONE = "0917-000-0000";
    private static final String DEFAULT_TIMEZONE = "Asia/Manila";
    private static final double DEFAULT_TAX_RATE = 3.0;
    private static final String DEFAULT_RECEIPT_FOOTER = "Thank you for shopping with us!";
    private static final int DEFAULT_SESSION_TIMEOUT = 30;

    private final SystemSettingRepository systemSettingRepository;
    private final AuditRecorder auditRecorder;

    @Value("${app.auth.root-admin-username}")
    private String rootAdminUsername;

    /** Returns the effective system settings, falling back to defaults for unset keys. */
    @Transactional(readOnly = true)
    public SystemSettingsResponse getSettings() {
        Map<String, String> values = loadAllAsMap();

        return SystemSettingsResponse.builder()
                .storeName(getString(values, KEY_STORE_NAME, DEFAULT_STORE_NAME))
                .storeAddress(getString(values, KEY_STORE_ADDRESS, DEFAULT_STORE_ADDRESS))
                .storePhone(getString(values, KEY_STORE_PHONE, DEFAULT_STORE_PHONE))
                .timezone(getString(values, KEY_TIMEZONE, DEFAULT_TIMEZONE))
                .taxRate(getDouble(values, KEY_POS_TAX_RATE, DEFAULT_TAX_RATE))
                .receiptFooter(getString(values, KEY_POS_RECEIPT_FOOTER, DEFAULT_RECEIPT_FOOTER))
                .autoPrintReceipt(getBoolean(values, KEY_POS_AUTO_PRINT, false))
                .warnLowStockPos(getBoolean(values, KEY_POS_WARN_LOW_STOCK, true))
                .notifyLowStock(getBoolean(values, KEY_NOTIFY_LOW_STOCK, true))
                .notifyOrders(getBoolean(values, KEY_NOTIFY_ORDERS, true))
                .notifyReturns(getBoolean(values, KEY_NOTIFY_RETURNS, true))
                .notifySecurity(getBoolean(values, KEY_NOTIFY_SECURITY, true))
                .sessionTimeoutMinutes(getInt(values, KEY_SECURITY_TIMEOUT, DEFAULT_SESSION_TIMEOUT))
                .singleSession(getBoolean(values, KEY_SECURITY_SINGLE_SESSION, true))
                .enforceStrongPassword(getBoolean(values, KEY_SECURITY_STRONG_PASSWORD, true))
                .build();
    }

    /**
     * Applies the provided system settings on behalf of the Root Administrator and
     * returns the saved result. Only non-null request fields are written.
     */
    @Transactional
    public SystemSettingsResponse updateSettings(String actorUsername, UpdateSystemSettingsRequest req) {
        if (actorUsername == null
                || rootAdminUsername == null
                || !actorUsername.trim().equalsIgnoreCase(rootAdminUsername.trim())) {
            throw new ForbiddenException("Only the Root Administrator can modify system settings.");
        }

        applyStoreSettings(req);
        applyPosSettings(req);
        applyNotificationSettings(req);
        applySecuritySettings(req);

        auditRecorder.recordByActor(actorUsername, "UPDATE_SETTINGS", "system_settings", null,
                "User '" + actorUsername.trim() + "' updated system settings");

        return getSettings();
    }

    /** Returns whether a single active session per account is enforced (default true). */
    @Transactional(readOnly = true)
    public boolean isSingleSessionEnabled() {
        return systemSettingRepository.findById(KEY_SECURITY_SINGLE_SESSION)
                .map(s -> Boolean.parseBoolean(s.getSettingValue()))
                .orElse(true);
    }

    /** Returns whether strong password complexity is enforced (default true). */
    @Transactional(readOnly = true)
    public boolean isStrongPasswordEnforced() {
        return systemSettingRepository.findById(KEY_SECURITY_STRONG_PASSWORD)
                .map(s -> Boolean.parseBoolean(s.getSettingValue()))
                .orElse(true);
    }

    /** Returns whether low-stock alerts are enabled (default true). */
    @Transactional(readOnly = true)
    public boolean isNotifyLowStockEnabled() {
        return systemSettingRepository.findById(KEY_NOTIFY_LOW_STOCK)
                .map(s -> Boolean.parseBoolean(s.getSettingValue()))
                .orElse(true);
    }

    /** Returns whether purchase-order alerts are enabled (default true). */
    @Transactional(readOnly = true)
    public boolean isNotifyOrdersEnabled() {
        return systemSettingRepository.findById(KEY_NOTIFY_ORDERS)
                .map(s -> Boolean.parseBoolean(s.getSettingValue()))
                .orElse(true);
    }

    private void applyStoreSettings(UpdateSystemSettingsRequest req) {
        if (req.getStoreName() != null) {
            upsert(KEY_STORE_NAME, req.getStoreName().trim(), "Store display name for receipts and reports");
        }
        if (req.getStoreAddress() != null) {
            upsert(KEY_STORE_ADDRESS, req.getStoreAddress().trim(), "Store physical address for receipts and reports");
        }
        if (req.getStorePhone() != null) {
            upsert(KEY_STORE_PHONE, req.getStorePhone().trim(), "Store contact phone number");
        }
        if (req.getTimezone() != null && !req.getTimezone().isBlank()) {
            upsert(KEY_TIMEZONE, req.getTimezone().trim(), "Store timezone");
        }
    }

    private void applyPosSettings(UpdateSystemSettingsRequest req) {
        if (req.getTaxRate() != null) {
            upsert(KEY_POS_TAX_RATE, String.valueOf(req.getTaxRate()), "Default POS tax percentage");
        }
        if (req.getReceiptFooter() != null) {
            upsert(KEY_POS_RECEIPT_FOOTER, req.getReceiptFooter().trim(), "Thermal receipt footer message");
        }
        if (req.getAutoPrintReceipt() != null) {
            upsert(KEY_POS_AUTO_PRINT, String.valueOf(req.getAutoPrintReceipt()), "Auto-open print dialog after checkout");
        }
        if (req.getWarnLowStockPos() != null) {
            upsert(KEY_POS_WARN_LOW_STOCK, String.valueOf(req.getWarnLowStockPos()), "Highlight low-stock items in POS");
        }
    }

    private void applyNotificationSettings(UpdateSystemSettingsRequest req) {
        if (req.getNotifyLowStock() != null) {
            upsert(KEY_NOTIFY_LOW_STOCK, String.valueOf(req.getNotifyLowStock()), "Enable low-stock alerts");
        }
        if (req.getNotifyOrders() != null) {
            upsert(KEY_NOTIFY_ORDERS, String.valueOf(req.getNotifyOrders()), "Enable purchase order alerts");
        }
        if (req.getNotifyReturns() != null) {
            upsert(KEY_NOTIFY_RETURNS, String.valueOf(req.getNotifyReturns()), "Enable return alerts");
        }
        if (req.getNotifySecurity() != null) {
            upsert(KEY_NOTIFY_SECURITY, String.valueOf(req.getNotifySecurity()), "Enable security alerts");
        }
    }

    private void applySecuritySettings(UpdateSystemSettingsRequest req) {
        if (req.getSessionTimeoutMinutes() != null) {
            upsert(KEY_SECURITY_TIMEOUT, String.valueOf(req.getSessionTimeoutMinutes()), "Idle session timeout in minutes");
        }
        if (req.getSingleSession() != null) {
            upsert(KEY_SECURITY_SINGLE_SESSION, String.valueOf(req.getSingleSession()), "Enforce single active session per account");
        }
        if (req.getEnforceStrongPassword() != null) {
            upsert(KEY_SECURITY_STRONG_PASSWORD, String.valueOf(req.getEnforceStrongPassword()), "Enforce strong password complexity");
        }
    }

    private void upsert(String key, String value, String description) {
        SystemSetting setting = systemSettingRepository.findById(key)
                .orElseGet(() -> SystemSetting.builder()
                        .settingKey(key)
                        .description(description)
                        .build());
        setting.setSettingValue(value == null ? "" : value);
        if (setting.getDescription() == null || setting.getDescription().isBlank()) {
            setting.setDescription(description);
        }
        systemSettingRepository.save(setting);
    }

    private Map<String, String> loadAllAsMap() {
        Map<String, String> map = new HashMap<>();
        for (SystemSetting item : systemSettingRepository.findAll()) {
            map.put(item.getSettingKey(), item.getSettingValue());
        }
        return map;
    }

    private String getString(Map<String, String> map, String key, String fallback) {
        String val = map.get(key);
        return (val == null || val.isBlank()) ? fallback : val;
    }

    private double getDouble(Map<String, String> map, String key, double fallback) {
        String val = map.get(key);
        if (val == null || val.isBlank()) return fallback;
        try {
            return Double.parseDouble(val.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private int getInt(Map<String, String> map, String key, int fallback) {
        String val = map.get(key);
        if (val == null || val.isBlank()) return fallback;
        try {
            return Integer.parseInt(val.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private boolean getBoolean(Map<String, String> map, String key, boolean fallback) {
        String val = map.get(key);
        if (val == null || val.isBlank()) return fallback;
        return Boolean.parseBoolean(val.trim());
    }
}
