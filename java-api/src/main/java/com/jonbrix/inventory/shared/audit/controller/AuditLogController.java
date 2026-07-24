package com.jonbrix.inventory.shared.audit.controller;

import com.jonbrix.inventory.shared.audit.dto.AuditLogItemResponse;
import com.jonbrix.inventory.shared.audit.dto.AuditLogSummaryResponse;
import com.jonbrix.inventory.shared.audit.service.AuditLogService;
import com.jonbrix.inventory.shared.dto.ApiResponse;
import com.jonbrix.inventory.shared.dto.PagedResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

/**
 * REST endpoints for browsing the audit trail: KPI summary, the filtered and
 * paged log listing, and a single record's details. All work is delegated to
 * {@link AuditLogService}.
 */
@RestController
@RequestMapping("/api/audit-logs")
@RequiredArgsConstructor
public class AuditLogController {

    private final AuditLogService auditLogService;

    /** Returns the audit-log KPI summary. */
    @GetMapping("/summary")
    public ResponseEntity<ApiResponse<AuditLogSummaryResponse>> getSummary() {
        return ResponseEntity.ok(ApiResponse.ok(auditLogService.getSummary()));
    }

    /** Lists audit logs with pagination and optional filters. */
    @GetMapping
    public ResponseEntity<ApiResponse<PagedResponse<AuditLogItemResponse>>> listLogs(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(required = false) String action,
            @RequestParam(required = false) String entityType,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
            @RequestParam(required = false) String search
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                auditLogService.listLogs(page, size, action, entityType, fromDate, toDate, search)
        ));
    }

    /** Returns the details of a single audit log record. */
    @GetMapping("/{logId}")
    public ResponseEntity<ApiResponse<AuditLogItemResponse>> getLogDetails(
            @PathVariable Long logId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(auditLogService.getLogDetails(logId)));
    }
}
