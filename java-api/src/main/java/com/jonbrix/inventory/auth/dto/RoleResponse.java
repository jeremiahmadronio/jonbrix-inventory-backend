package com.jonbrix.inventory.auth.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.List;

@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RoleResponse {

    private Long roleId;
    private String name;
    private String description;

    @JsonProperty("isSystemAdmin")
    private boolean isSystemAdmin;

    private long userCount;
    private List<RolePermissionGroupDto> permissions;
}
