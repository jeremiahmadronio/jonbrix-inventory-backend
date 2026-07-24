package com.jonbrix.inventory.analytics.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Shared date/time and number helpers used by the report assemblers.
 *
 * <p>Centralises the reporting timezone (Asia/Manila), the two date formats, the
 * date-range filter, and the percentage math so each assembler does not repeat
 * them.
 */
final class ReportSupport {

    static final ZoneId MANILA_ZONE = ZoneId.of("Asia/Manila");
    static final DateTimeFormatter SHORT_DATE_FMT = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH);
    static final DateTimeFormatter CHART_DAY_FMT = DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH);

    private ReportSupport() {
    }

    /** Returns {@code true} when the date falls inside the inclusive {@code [from, to]} range (open ends allowed). */
    static boolean isWithinDateRange(LocalDate target, LocalDate from, LocalDate to) {
        if (from == null && to == null) return true;
        if (target == null) return false;
        if (from != null && target.isBefore(from)) return false;
        if (to != null && target.isAfter(to)) return false;
        return true;
    }

    /** Converts an instant-based timestamp to its Manila-local date, or {@code null}. */
    static LocalDate toLocalDate(OffsetDateTime dt) {
        return dt != null ? dt.atZoneSameInstant(MANILA_ZONE).toLocalDate() : null;
    }

    /** Formats a date as {@code MMM d, yyyy}, or an em dash when {@code null}. */
    static String formatDate(LocalDate date) {
        return date != null ? date.format(SHORT_DATE_FMT) : "—";
    }

    /** {@code part} as a rounded percentage of {@code total} (one decimal), or {@code 0.0}. */
    static double percentOf(BigDecimal part, BigDecimal total) {
        if (total == null || total.compareTo(BigDecimal.ZERO) <= 0) return 0.0;
        return part.multiply(BigDecimal.valueOf(100))
                .divide(total, 1, RoundingMode.HALF_UP)
                .doubleValue();
    }

    /** {@code part} as a rounded percentage of {@code total} (one decimal), or {@code 0.0}. */
    static double percentOf(long part, long total) {
        if (total <= 0) return 0.0;
        return BigDecimal.valueOf(part)
                .multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(total), 1, RoundingMode.HALF_UP)
                .doubleValue();
    }
}
