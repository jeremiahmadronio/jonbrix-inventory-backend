package com.jonbrix.inventory.shared.audit.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AuditLogSummaryResponse {

    private long totalEvents;
    private long todayEvents;
    private long uniqueUsers;
    private long criticalEvents;
    private List<String> actions;
    private List<String> entityTypes;
}
