package com.jonbrix.inventory.shared.notification.service;

import com.jonbrix.inventory.analytics.dto.ReportsOverviewResponse;
import com.jonbrix.inventory.analytics.service.ReportsService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.ZoneOffset;

/**
 * Emits one end-of-day notification summarising the day's completed sales.
 * Runs late in the store day (UTC+8) and reuses the reports overview so the
 * figures match what the Reports page shows.
 */
@Component
@RequiredArgsConstructor
public class DailySalesSummaryScheduler {

    private static final Logger log = LoggerFactory.getLogger(DailySalesSummaryScheduler.class);
    private static final ZoneOffset STORE_OFFSET = ZoneOffset.ofHours(8);

    private final ReportsService reportsService;
    private final NotificationService notificationService;

    /** Fires daily at 23:30 store time (UTC+8). */
    @Scheduled(cron = "0 30 23 * * *", zone = "Asia/Manila")
    public void generateDailySalesSummary() {
        LocalDate today = LocalDate.now(STORE_OFFSET);
        try {
            ReportsOverviewResponse overview = reportsService.getOverview(today, today);
            ReportsOverviewResponse.SummaryKpis kpis = overview.getKpis();
            long completedInvoices = kpis.getCompletedInvoices();
            if (completedInvoices <= 0) {
                return;
            }
            notificationService.notifyDailySalesSummary(kpis.getGrossRevenue(), completedInvoices);
        } catch (Exception ex) {
            log.error("Failed to generate the daily sales summary notification", ex);
        }
    }
}
