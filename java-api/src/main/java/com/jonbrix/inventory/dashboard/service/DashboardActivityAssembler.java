package com.jonbrix.inventory.dashboard.service;

import com.jonbrix.inventory.dashboard.dto.DashboardOverviewResponse;
import com.jonbrix.inventory.shared.audit.model.AuditLog;
import com.jonbrix.inventory.shared.audit.repository.AuditLogRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Builds the recent-activity feed for the dashboard overview from the audit log.
 */
@Component
@RequiredArgsConstructor
class DashboardActivityAssembler {

    private static final int RECENT_ACTIVITY_LIMIT = 6;

    private final AuditLogRepository auditLogRepository;

    /** The audit-derived figures consumed by the dashboard overview. */
    record Section(List<DashboardOverviewResponse.RecentActivityItem> recentActivities) {
    }

    Section assemble() {
        List<DashboardOverviewResponse.RecentActivityItem> recentActivities = auditLogRepository
                .findRecentWithUser(PageRequest.of(0, RECENT_ACTIVITY_LIMIT))
                .stream()
                .map(this::toRecentActivity)
                .toList();
        return new Section(recentActivities);
    }

    private DashboardOverviewResponse.RecentActivityItem toRecentActivity(AuditLog log) {
        return DashboardOverviewResponse.RecentActivityItem.builder()
                .logId(log.getLogId())
                .action(log.getAction())
                .entityType(log.getEntityType())
                .details(log.getDetails())
                .actorName(log.getUser() != null ? log.getUser().getFullName() : "System")
                .createdAt(log.getCreatedAt())
                .build();
    }
}
