package com.jonbrix.inventory.archive.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.OffsetDateTime;

@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ArchivedUserItemResponse {

    private Long userId;
    private String userCode;
    private String username;
    private String fullName;
    private String email;
    private String roleName;
    private String status;
    private OffsetDateTime createdAt;
    private OffsetDateTime deletedAt;
    private Long daysRemaining;
    private LocalDate scheduledDeleteDate;
}
