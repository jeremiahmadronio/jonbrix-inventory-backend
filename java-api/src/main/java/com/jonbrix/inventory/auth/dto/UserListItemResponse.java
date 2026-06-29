package com.jonbrix.inventory.auth.dto;

import lombok.Builder;
import lombok.Getter;

import java.time.OffsetDateTime;

@Getter
@Builder
public class UserListItemResponse {
    private Long userId;
    private String userCode;
    private String username;
    private String fullName;
    private String email;
    private Long roleId;
    private String roleName;
    private String status;
    private OffsetDateTime lastLoginAt;
    private OffsetDateTime createdAt;
}
