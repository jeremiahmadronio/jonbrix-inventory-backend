package com.jonbrix.inventory.archive.service;

import com.jonbrix.inventory.archive.dto.ArchiveRetentionResponse;
import com.jonbrix.inventory.shared.audit.service.AuditRecorder;
import com.jonbrix.inventory.shared.exception.BadRequestException;
import com.jonbrix.inventory.shared.settings.model.SystemSetting;
import com.jonbrix.inventory.shared.settings.repository.SystemSettingRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Manages the Deleted Folder auto-delete retention setting.
 */
@Service
@RequiredArgsConstructor
public class ArchiveRetentionService {

    private static final String RETENTION_SETTING_KEY = "deleted_folder_retention_days";

    private final SystemSettingRepository systemSettingRepository;
    private final AuditRecorder auditRecorder;
    private final ArchiveSupport support;

    @Transactional(readOnly = true)
    public ArchiveRetentionResponse getRetentionSetting() {
        int days = support.readRetentionDays();
        return ArchiveRetentionResponse.builder()
                .retentionDays(days)
                .autoDeleteEnabled(days > 0)
                .build();
    }

    @Transactional
    public ArchiveRetentionResponse updateRetentionSetting(int retentionDays, String actorUsername) {
        if (retentionDays < 0 || retentionDays > 3650) {
            throw new BadRequestException("Retention days must be between 0 and 3650.");
        }

        SystemSetting setting = systemSettingRepository.findById(RETENTION_SETTING_KEY)
                .orElseGet(() -> SystemSetting.builder()
                        .settingKey(RETENTION_SETTING_KEY)
                        .description("Auto-delete retention period in days for Deleted Folder")
                        .build());

        setting.setSettingValue(String.valueOf(retentionDays));
        systemSettingRepository.save(setting);

        auditRecorder.recordByActor(
                actorUsername,
                "UPDATE_SETTINGS",
                "system_settings",
                null,
                retentionDays == 0
                        ? "Disabled Deleted Folder auto-delete retention (manual deletion only)."
                        : "Updated Deleted Folder auto-delete retention to " + retentionDays + " days."
        );

        return ArchiveRetentionResponse.builder()
                .retentionDays(retentionDays)
                .autoDeleteEnabled(retentionDays > 0)
                .build();
    }
}
