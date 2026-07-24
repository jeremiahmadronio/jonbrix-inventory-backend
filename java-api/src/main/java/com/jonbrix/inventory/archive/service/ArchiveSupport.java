package com.jonbrix.inventory.archive.service;

import com.jonbrix.inventory.shared.dto.PagedResponse;
import com.jonbrix.inventory.shared.exception.BadRequestException;
import com.jonbrix.inventory.shared.settings.model.SystemSetting;
import com.jonbrix.inventory.shared.settings.repository.SystemSettingRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * Shared helpers for the archive services: retention lookup, stage validation,
 * case-insensitive search matching, paging math, and the deleted-folder
 * countdown computation. Keeps every entity service focused on its own entity.
 */
@Component
@RequiredArgsConstructor
class ArchiveSupport {

    private static final String RETENTION_SETTING_KEY = "deleted_folder_retention_days";
    private static final int DEFAULT_RETENTION_DAYS = 30;

    private final SystemSettingRepository systemSettingRepository;

    /** Reads the configured Deleted Folder retention period in days. */
    int readRetentionDays() {
        return systemSettingRepository.findById(RETENTION_SETTING_KEY)
                .map(SystemSetting::getSettingValue)
                .map(val -> {
                    try {
                        return Math.max(0, Integer.parseInt(val.trim()));
                    } catch (NumberFormatException ex) {
                        return DEFAULT_RETENTION_DAYS;
                    }
                })
                .orElse(DEFAULT_RETENTION_DAYS);
    }

    /** Validates and canonicalizes the archive stage to {@code "Archived"} or {@code "Deleted"}. */
    String normalizeStage(String raw) {
        if (raw == null || raw.isBlank() || "Archived".equalsIgnoreCase(raw.trim())) {
            return "Archived";
        }
        if ("Deleted".equalsIgnoreCase(raw.trim())) {
            return "Deleted";
        }
        throw new BadRequestException("Invalid archive stage. Must be 'Archived' or 'Deleted'.");
    }

    boolean containsIgnoreCase(String value, String queryLower) {
        return value != null && value.toLowerCase().contains(queryLower);
    }

    static int safePage(int page) {
        return Math.max(1, page);
    }

    static int safeSize(int size) {
        return Math.min(Math.max(1, size), 100);
    }

    static String query(String search) {
        return search == null ? "" : search.trim().toLowerCase();
    }

    static int totalPages(long totalItems, int size) {
        return Math.max(1, (int) Math.ceil((double) totalItems / size));
    }

    /** Builds a page response for an already-mapped in-memory sublist. */
    static <R> PagedResponse<R> paged(List<R> items, long totalItems, int page, int size) {
        return PagedResponse.<R>builder()
                .items(items)
                .page(page)
                .size(size)
                .totalItems(totalItems)
                .totalPages(totalPages(totalItems, size))
                .build();
    }

    /**
     * Computes the deleted-folder countdown for an item shown in the Deleted stage.
     *
     * @param stage              normalized stage ({@code "Archived"} or {@code "Deleted"})
     * @param effectiveDeletedAt the reference timestamp for the countdown, or {@code null}
     * @param retentionDays      configured retention period; {@code 0} disables the countdown
     * @param now                current time used to derive the remaining duration
     */
    static RetentionInfo retention(String stage, OffsetDateTime effectiveDeletedAt, int retentionDays, OffsetDateTime now) {
        if ("Deleted".equals(stage) && retentionDays > 0 && effectiveDeletedAt != null) {
            OffsetDateTime scheduledAt = effectiveDeletedAt.plusDays(retentionDays);
            long secondsLeft = Duration.between(now, scheduledAt).getSeconds();
            long daysRemaining = secondsLeft <= 0 ? 0L : (long) Math.ceil(secondsLeft / 86400.0);
            return new RetentionInfo(daysRemaining, scheduledAt.toLocalDate());
        }
        return new RetentionInfo(null, null);
    }

    /** The scheduled-permanent-deletion countdown shown on deleted rows. */
    record RetentionInfo(Long daysRemaining, LocalDate scheduledDeleteDate) {
    }
}
