package com.jonbrix.inventory.auth.service;

import com.jonbrix.inventory.auth.dto.AuthUserResponse;
import com.jonbrix.inventory.auth.model.Permission;
import com.jonbrix.inventory.auth.model.PermissionCatalog;
import com.jonbrix.inventory.auth.model.User;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Builds {@link AuthUserResponse} payloads (profile fields plus resolved
 * permissions) so services do not each re-implement the mapping.
 */
@Component
@RequiredArgsConstructor
public class AuthUserMapper {

    private final RootAdminResolver rootAdminResolver;

    /**
     * Maps a {@link User} to the {@link AuthUserResponse} sent to the client,
     * resolving the permission map: administrators (root or Administrator role)
     * receive every catalog permission, other users receive only their role's
     * canonical permissions.
     *
     * @param user the account to map (its role and permissions should be loaded)
     * @return the profile payload, including the {@code isRootAdmin} flag
     */
    public AuthUserResponse toResponse(User user) {
        boolean rootAdmin = rootAdminResolver.isRootAdmin(user);
        boolean isSystemAdmin = rootAdminResolver.isAdminAccount(user);

        Map<String, List<String>> permissionsMap;
        if (isSystemAdmin) {
            permissionsMap = PermissionCatalog.buildFullPermissionsMap();
        } else {
            permissionsMap = new LinkedHashMap<>();
            if (user.getRole() != null && user.getRole().getPermissions() != null) {
                for (Permission permission : user.getRole().getPermissions()) {
                    if (!PermissionCatalog.isCanonical(permission.getModuleName(), permission.getActionName())) {
                        continue;
                    }
                    permissionsMap
                            .computeIfAbsent(permission.getModuleName(), k -> new ArrayList<>())
                            .add(permission.getActionName());
                }
            }
        }

        return AuthUserResponse.builder()
                .userId(user.getUserId())
                .username(user.getUsername())
                .fullName(user.getFullName())
                .employeeCode(user.getEmployeeCode())
                .email(user.getEmail())
                .address(user.getAddress())
                .role(user.getRole() != null ? user.getRole().getRoleName() : null)
                .avatarUrl(user.getAvatarUrl())
                .isRootAdmin(rootAdmin)
                .mustChangePassword(Boolean.TRUE.equals(user.getMustChangePassword()))
                .totpEnabled(Boolean.TRUE.equals(user.getTotpEnabled()))
                .permissions(permissionsMap)
                .build();
    }
}
