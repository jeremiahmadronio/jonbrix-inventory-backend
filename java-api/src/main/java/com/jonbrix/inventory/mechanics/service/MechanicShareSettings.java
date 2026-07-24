package com.jonbrix.inventory.mechanics.service;

import com.jonbrix.inventory.shared.settings.model.SystemSetting;
import com.jonbrix.inventory.shared.settings.repository.SystemSettingRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Single owner of the mechanic/store revenue-split setting. Resolves the current
 * mechanic share percentage (with a safe default when the setting is missing or
 * malformed) and persists updates to it.
 */
@Component
@RequiredArgsConstructor
public class MechanicShareSettings {

    static final String COMMISSION_RATE_KEY = "mechanic_commission_rate";
    private static final int DEFAULT_MECHANIC_SHARE_PERCENT = 80;

    private final SystemSettingRepository systemSettingRepository;

    /** Returns the mechanic share percentage, clamped to 0..100. */
    public int currentPercent() {
        return systemSettingRepository.findById(COMMISSION_RATE_KEY)
                .map(SystemSetting::getSettingValue)
                .map(val -> {
                    try {
                        int parsed = Integer.parseInt(val.trim());
                        return Math.min(100, Math.max(0, parsed));
                    } catch (NumberFormatException ex) {
                        return DEFAULT_MECHANIC_SHARE_PERCENT;
                    }
                })
                .orElse(DEFAULT_MECHANIC_SHARE_PERCENT);
    }

    /** Persists a new mechanic share percentage (expected to be 0..100). */
    void updatePercent(int share) {
        SystemSetting setting = systemSettingRepository.findById(COMMISSION_RATE_KEY)
                .orElseGet(() -> SystemSetting.builder()
                        .settingKey(COMMISSION_RATE_KEY)
                        .description("Percentage of service revenue allocated to the assigned mechanic.")
                        .build());
        setting.setSettingValue(String.valueOf(share));
        systemSettingRepository.save(setting);
    }
}
