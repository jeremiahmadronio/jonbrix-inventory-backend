package com.jonbrix.inventory.shared.audit.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.OffsetDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AuditLogItemResponse {

    private Long logId;
    private String logCode;
    private String fullName;
    private String username;
    private String roleName;
    private String action;
    private String entityType;
    private Long entityId;
    private String details;
    private OffsetDateTime createdAt;
}
