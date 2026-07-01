package com.jonbrix.inventory.auth.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.OffsetDateTime;

@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserListItemResponse {

    private Long userId;
    private String userCode;
    private String username;
    private String fullName;
    private String email;
    private Long roleId;
    private String roleName;
    private String status;

    @JsonProperty("isLocked")
    private boolean isLocked;

    private OffsetDateTime lastLoginAt;
    private OffsetDateTime createdAt;
}
