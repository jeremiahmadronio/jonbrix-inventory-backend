package com.jonbrix.inventory.shared.audit.service;

import com.jonbrix.inventory.auth.model.User;
import com.jonbrix.inventory.shared.audit.dto.AuditLogItemResponse;
import com.jonbrix.inventory.shared.audit.dto.AuditLogSummaryResponse;
import com.jonbrix.inventory.shared.audit.model.AuditLog;
import com.jonbrix.inventory.shared.audit.repository.AuditLogRepository;
import com.jonbrix.inventory.shared.dto.PagedResponse;
import com.jonbrix.inventory.shared.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;

/**
 * Read-only audit-log queries: the dashboard-style summary aggregates, the
 * filtered and paged log listing, and a single record's details. Audit entries
 * are written by {@link AuditRecorder}; this service only reads them.
 */
@Service
@RequiredArgsConstructor
public class AuditLogService {

    private static final ZoneOffset MANILA_OFFSET = ZoneOffset.ofHours(8);

    private final AuditLogRepository auditLogRepository;

    /** Returns KPI aggregates: totals, today's events, unique users and filter facets. */
    @Transactional(readOnly = true)
    public AuditLogSummaryResponse getSummary() {
        OffsetDateTime startOfToday = LocalDate.now(MANILA_OFFSET)
                .atStartOfDay()
                .atOffset(MANILA_OFFSET);

        return AuditLogSummaryResponse.builder()
                .totalEvents(auditLogRepository.count())
                .todayEvents(auditLogRepository.countSince(startOfToday))
                .uniqueUsers(auditLogRepository.countDistinctUsers())
                .criticalEvents(auditLogRepository.countCriticalActions())
                .actions(auditLogRepository.findDistinctActions())
                .entityTypes(auditLogRepository.findDistinctEntityTypes())
                .build();
    }

    /** Lists audit logs with pagination and optional action/entity/date/search filters. */
    @Transactional(readOnly = true)
    public PagedResponse<AuditLogItemResponse> listLogs(
            int page,
            int size,
            String action,
            String entityType,
            LocalDate fromDate,
            LocalDate toDate,
            String search
    ) {
        int safePage = Math.max(1, page);
        int safeSize = Math.min(Math.max(1, size), 100);
        String actionFilter = normalizeFilter(action);
        String entityFilter = normalizeFilter(entityType);
        String query = search == null ? "" : search.trim().toLowerCase(Locale.ENGLISH);

        OffsetDateTime fromTs = fromDate != null
                ? fromDate.atStartOfDay().atOffset(MANILA_OFFSET)
                : null;
        OffsetDateTime toTs = toDate != null
                ? toDate.plusDays(1).atStartOfDay().atOffset(MANILA_OFFSET)
                : null;

        List<AuditLogItemResponse> filtered = auditLogRepository.findAllWithUserOrderByCreatedAtDesc()
                .stream()
                .filter(log -> matchesFilters(log, actionFilter, entityFilter, fromTs, toTs))
                .map(this::toItemResponse)
                .filter(item -> matchesSearch(item, query))
                .toList();

        return paginate(filtered, safePage, safeSize);
    }

    /** Returns the details of a single audit log record. */
    @Transactional(readOnly = true)
    public AuditLogItemResponse getLogDetails(Long logId) {
        AuditLog log = auditLogRepository.findByIdWithUser(logId)
                .orElseThrow(() -> new ResourceNotFoundException("Audit log record not found."));
        return toItemResponse(log);
    }

    private boolean matchesFilters(
            AuditLog log,
            String actionFilter,
            String entityFilter,
            OffsetDateTime fromTs,
            OffsetDateTime toTs
    ) {
        if (actionFilter != null
                && (log.getAction() == null || !log.getAction().equalsIgnoreCase(actionFilter))) {
            return false;
        }
        if (entityFilter != null
                && (log.getEntityType() == null || !log.getEntityType().equalsIgnoreCase(entityFilter))) {
            return false;
        }
        if (fromTs != null && (log.getCreatedAt() == null || log.getCreatedAt().isBefore(fromTs))) {
            return false;
        }
        if (toTs != null && (log.getCreatedAt() == null || !log.getCreatedAt().isBefore(toTs))) {
            return false;
        }
        return true;
    }

    private boolean matchesSearch(AuditLogItemResponse item, String query) {
        if (query.isEmpty()) {
            return true;
        }
        String hay = (
                safeLower(item.getLogCode()) + " " +
                safeLower(item.getFullName()) + " " +
                safeLower(item.getUsername()) + " " +
                safeLower(item.getRoleName()) + " " +
                safeLower(item.getAction()) + " " +
                safeLower(item.getEntityType()) + " " +
                safeLower(item.getDetails())
        );
        return hay.contains(query);
    }

    private PagedResponse<AuditLogItemResponse> paginate(List<AuditLogItemResponse> items, int page, int size) {
        int totalItems = items.size();
        int totalPages = Math.max(1, (int) Math.ceil((double) totalItems / size));
        int fromIdx = Math.min((page - 1) * size, totalItems);
        int toIdx = Math.min(fromIdx + size, totalItems);
        List<AuditLogItemResponse> pageItems = items.subList(fromIdx, toIdx);

        return PagedResponse.<AuditLogItemResponse>builder()
                .items(pageItems)
                .page(page)
                .size(size)
                .totalItems(totalItems)
                .totalPages(totalPages)
                .build();
    }

    private AuditLogItemResponse toItemResponse(AuditLog log) {
        User user = log.getUser();
        String fullName = user != null && user.getFullName() != null && !user.getFullName().isBlank()
                ? user.getFullName()
                : "System";
        String username = user != null ? user.getUsername() : "system";
        String roleName = user != null && user.getRole() != null
                ? user.getRole().getRoleName()
                : "System";

        return AuditLogItemResponse.builder()
                .logId(log.getLogId())
                .logCode(String.format("AUD-%06d", log.getLogId() == null ? 0L : log.getLogId()))
                .fullName(fullName)
                .username(username)
                .roleName(roleName)
                .action(log.getAction())
                .entityType(log.getEntityType() != null ? log.getEntityType() : "System")
                .entityId(log.getEntityId())
                .details(log.getDetails() != null ? log.getDetails() : "")
                .createdAt(log.getCreatedAt())
                .build();
    }

    private String normalizeFilter(String raw) {
        if (raw == null || raw.trim().isEmpty() || "ALL".equalsIgnoreCase(raw.trim())) {
            return null;
        }
        return raw.trim();
    }

    private String safeLower(String val) {
        return val == null ? "" : val.toLowerCase(Locale.ENGLISH);
    }
}
