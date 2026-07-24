package com.jonbrix.inventory.dashboard.service;

import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Shared date formatting helpers used by the dashboard assemblers and the
 * orchestrating service, so the label formats are defined in one place.
 */
final class DashboardSupport {

    /** Chart axis label, e.g. {@code Oct 5}. */
    static final DateTimeFormatter CHART_DAY_FMT = DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH);

    /** Full short date, e.g. {@code Oct 5, 2026}. */
    static final DateTimeFormatter SHORT_DATE_FMT = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH);

    private DashboardSupport() {
    }
}
