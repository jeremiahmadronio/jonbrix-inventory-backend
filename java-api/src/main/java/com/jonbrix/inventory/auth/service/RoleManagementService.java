package com.jonbrix.inventory.auth.service;

import com.jonbrix.inventory.auth.dto.PermissionModuleResponse;
import com.jonbrix.inventory.auth.dto.RolePermissionGroupDto;
import com.jonbrix.inventory.auth.dto.RoleRequest;
import com.jonbrix.inventory.auth.dto.RoleResponse;
import com.jonbrix.inventory.auth.model.Permission;
import com.jonbrix.inventory.auth.model.PermissionCatalog;
import com.jonbrix.inventory.auth.model.Role;
import com.jonbrix.inventory.auth.model.User;
import com.jonbrix.inventory.auth.repository.PermissionRepository;
import com.jonbrix.inventory.auth.repository.RoleRepository;
import com.jonbrix.inventory.auth.repository.UserRepository;
import com.jonbrix.inventory.shared.audit.model.AuditLog;
import com.jonbrix.inventory.shared.audit.repository.AuditLogRepository;
import com.jonbrix.inventory.shared.exception.BadRequestException;
import com.jonbrix.inventory.shared.exception.DuplicateResourceException;
import com.jonbrix.inventory.shared.exception.ForbiddenException;
import com.jonbrix.inventory.shared.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class RoleManagementService {

    private static final String ADMIN_ROLE_NAME = "Administrator";

    private final RoleRepository roleRepository;
    private final PermissionRepository permissionRepository;
    private final UserRepository userRepository;
    private final AuditLogRepository auditLogRepository;

    @Transactional(readOnly = true)
    public List<PermissionModuleResponse> getPermissionCatalog() {
        return PermissionCatalog.MODULES.stream()
                .map(module -> PermissionModuleResponse.builder()
                        .id(module.id())
                        .name(module.name())
                        .actions(module.actions().stream()
                                .map(action -> PermissionModuleResponse.PermissionActionItem.builder()
                                        .id(action.id())
                                        .name(action.name())
                                        .build())
                                .toList())
                        .build())
                .toList();
    }

    @Transactional(readOnly = true)
    public List<RoleResponse> listActiveRoles() {
        List<Role> roles = roleRepository.findAllActiveWithPermissions();
        Map<Long, Long> activeUserCountByRole = userRepository.findAllActiveWithRole().stream()
                .filter(u -> u.getRole() != null)
                .collect(Collectors.groupingBy(u -> u.getRole().getRoleId(), Collectors.counting()));

        return roles.stream()
                .map(role -> toRoleResponse(role, activeUserCountByRole.getOrDefault(role.getRoleId(), 0L)))
                .toList();
    }

    @Transactional
    public RoleResponse createRole(RoleRequest request, String actorUsername) {
        String normalizedName = request.getName() == null ? "" : request.getName().trim();
        if (normalizedName.isEmpty()) {
            throw new BadRequestException("Role name is required.");
        }
        if (ADMIN_ROLE_NAME.equalsIgnoreCase(normalizedName)) {
            throw new BadRequestException("The Administrator role name is reserved.");
        }

        roleRepository.findByRoleNameIgnoreCaseWithPermissions(normalizedName).ifPresent(existing -> {
            throw new DuplicateResourceException("A role named '" + normalizedName + "' already exists.");
        });

        Set<Permission> resolvedPermissions = resolvePermissions(request.getPermissions());
        if (resolvedPermissions.isEmpty()) {
            throw new BadRequestException("Select at least one permission.");
        }

        Role role = Role.builder()
                .roleName(normalizedName)
                .description(normalizeDescription(request.getDescription()))
                .isActive(true)
                .permissions(resolvedPermissions)
                .build();

        Role saved = roleRepository.save(role);
        recordAudit(
                actorUsername,
                "CREATE_ROLE",
                saved.getRoleId(),
                "Created role '" + saved.getRoleName() + "' with " + resolvedPermissions.size() + " permissions"
        );

        return toRoleResponse(saved, 0L);
    }

    @Transactional
    public RoleResponse updateRole(Long roleId, RoleRequest request, String actorUsername) {
        Role role = roleRepository.findByIdWithPermissions(roleId)
                .orElseThrow(() -> new ResourceNotFoundException("Role not found."));

        if (!Boolean.TRUE.equals(role.getIsActive()) || role.getDeletedAt() != null || role.getPurgedAt() != null) {
            throw new BadRequestException("Archived or deleted roles cannot be edited.");
        }
        if (ADMIN_ROLE_NAME.equalsIgnoreCase(role.getRoleName())) {
            throw new ForbiddenException("Administrator role is locked and always has full access.");
        }

        String normalizedName = request.getName() == null ? "" : request.getName().trim();
        if (normalizedName.isEmpty()) {
            throw new BadRequestException("Role name is required.");
        }
        if (ADMIN_ROLE_NAME.equalsIgnoreCase(normalizedName)) {
            throw new BadRequestException("The Administrator role name is reserved.");
        }

        roleRepository.findByRoleNameIgnoreCaseWithPermissions(normalizedName).ifPresent(existing -> {
            if (!existing.getRoleId().equals(role.getRoleId())) {
                throw new DuplicateResourceException("A role named '" + normalizedName + "' already exists.");
            }
        });

        Set<Permission> resolvedPermissions = resolvePermissions(request.getPermissions());
        if (resolvedPermissions.isEmpty()) {
            throw new BadRequestException("Select at least one permission.");
        }

        String previousName = role.getRoleName();
        role.setRoleName(normalizedName);
        if (request.getDescription() != null) {
            role.setDescription(normalizeDescription(request.getDescription()));
        }
        role.setPermissions(resolvedPermissions);

        Role saved = roleRepository.save(role);

        long activeUsers = userRepository.findAllActiveWithRole().stream()
                .filter(u -> u.getRole() != null && saved.getRoleId().equals(u.getRole().getRoleId()))
                .count();

        recordAudit(
                actorUsername,
                "UPDATE_ROLE",
                saved.getRoleId(),
                "Updated role '" + previousName + "'"
                        + (previousName.equals(saved.getRoleName()) ? "" : " -> '" + saved.getRoleName() + "'")
                        + " (" + resolvedPermissions.size() + " permissions)"
        );

        return toRoleResponse(saved, activeUsers);
    }

    @Transactional
    public void archiveRole(Long roleId, String actorUsername) {
        Role role = roleRepository.findByIdWithPermissions(roleId)
                .orElseThrow(() -> new ResourceNotFoundException("Role not found."));

        if (ADMIN_ROLE_NAME.equalsIgnoreCase(role.getRoleName())) {
            throw new ForbiddenException("Administrator role cannot be archived.");
        }
        if (!Boolean.TRUE.equals(role.getIsActive()) || role.getDeletedAt() != null || role.getPurgedAt() != null) {
            throw new BadRequestException("Role is already archived or deleted.");
        }

        if (actorUsername != null && !actorUsername.isBlank()) {
            userRepository.findActiveByUsernameIgnoreCase(actorUsername).ifPresent(actor -> {
                if (actor.getRole() != null && role.getRoleId().equals(actor.getRole().getRoleId())) {
                    throw new ForbiddenException("You cannot archive your own current role.");
                }
            });
        }

        long activeUsers = userRepository.findAllActiveWithRole().stream()
                .filter(u -> u.getRole() != null && role.getRoleId().equals(u.getRole().getRoleId()))
                .count();
        if (activeUsers > 0) {
            throw new BadRequestException(
                    "Cannot archive role '" + role.getRoleName() + "' while "
                            + activeUsers + (activeUsers == 1 ? " active user is" : " active users are")
                            + " assigned to it."
            );
        }

        role.setIsActive(false);
        roleRepository.save(role);

        recordAudit(
                actorUsername,
                "ARCHIVE_ROLE",
                role.getRoleId(),
                "Archived role '" + role.getRoleName() + "'"
        );
    }

    @Transactional
    public void trashRole(Long roleId, String actorUsername) {
        Role role = roleRepository.findByIdWithPermissions(roleId)
                .orElseThrow(() -> new ResourceNotFoundException("Role not found."));

        if (ADMIN_ROLE_NAME.equalsIgnoreCase(role.getRoleName())) {
            throw new ForbiddenException("Administrator role cannot be deleted.");
        }
        if (role.getDeletedAt() != null || role.getPurgedAt() != null) {
            throw new BadRequestException("Role is already deleted.");
        }

        if (actorUsername != null && !actorUsername.isBlank()) {
            userRepository.findActiveByUsernameIgnoreCase(actorUsername).ifPresent(actor -> {
                if (actor.getRole() != null && role.getRoleId().equals(actor.getRole().getRoleId())) {
                    throw new ForbiddenException("You cannot delete your own current role.");
                }
            });
        }

        long activeUsers = userRepository.findAllActiveWithRole().stream()
                .filter(u -> u.getRole() != null && role.getRoleId().equals(u.getRole().getRoleId()))
                .count();
        if (activeUsers > 0) {
            throw new BadRequestException(
                    "Cannot delete role '" + role.getRoleName() + "' while "
                            + activeUsers + (activeUsers == 1 ? " active user is" : " active users are")
                            + " assigned to it."
            );
        }

        role.setIsActive(false);
        role.setDeletedAt(OffsetDateTime.now());
        roleRepository.save(role);

        recordAudit(
                actorUsername,
                "DELETE_ROLE",
                role.getRoleId(),
                "Moved role '" + role.getRoleName() + "' to Deleted Folder"
        );
    }

    private Set<Permission> resolvePermissions(List<RolePermissionGroupDto> groups) {
        if (groups == null || groups.isEmpty()) {
            return new HashSet<>();
        }

        Map<String, Permission> existingIndex = new HashMap<>();
        for (Permission existing : permissionRepository.findAll()) {
            existingIndex.put(
                    PermissionCatalog.key(existing.getModuleName(), existing.getActionName()),
                    existing
            );
        }

        Set<Permission> resolved = new HashSet<>();
        for (RolePermissionGroupDto group : groups) {
            if (group == null || group.getModule() == null || group.getActions() == null) {
                continue;
            }
            String moduleId = group.getModule().trim();
            for (String rawAction : group.getActions()) {
                if (rawAction == null || rawAction.isBlank()) {
                    continue;
                }
                String actionId = rawAction.trim();
                if (!PermissionCatalog.isCanonical(moduleId, actionId)) {
                    continue;
                }
                String key = PermissionCatalog.key(moduleId, actionId);
                Permission permission = existingIndex.get(key);
                if (permission == null) {
                    permission = permissionRepository.save(
                            Permission.builder()
                                    .moduleName(moduleId)
                                    .actionName(actionId)
                                    .build()
                    );
                    existingIndex.put(key, permission);
                }
                resolved.add(permission);
            }
        }
        return resolved;
    }

    private RoleResponse toRoleResponse(Role role, long userCount) {
        boolean isSystemAdmin = ADMIN_ROLE_NAME.equalsIgnoreCase(role.getRoleName());
        List<RolePermissionGroupDto> permissionGroups = new ArrayList<>();

        if (isSystemAdmin) {
            for (PermissionCatalog.ModuleDef module : PermissionCatalog.MODULES) {
                permissionGroups.add(RolePermissionGroupDto.builder()
                        .module(module.id())
                        .actions(module.actions().stream().map(PermissionCatalog.ActionDef::id).toList())
                        .build());
            }
        } else {
            Set<String> grantedKeys = role.getPermissions().stream()
                    .map(p -> PermissionCatalog.key(p.getModuleName(), p.getActionName()))
                    .collect(Collectors.toSet());

            for (PermissionCatalog.ModuleDef module : PermissionCatalog.MODULES) {
                List<String> grantedActions = module.actions().stream()
                        .map(PermissionCatalog.ActionDef::id)
                        .filter(actionId -> grantedKeys.contains(PermissionCatalog.key(module.id(), actionId)))
                        .toList();
                if (!grantedActions.isEmpty()) {
                    permissionGroups.add(RolePermissionGroupDto.builder()
                            .module(module.id())
                            .actions(grantedActions)
                            .build());
                }
            }
        }

        return RoleResponse.builder()
                .roleId(role.getRoleId())
                .name(role.getRoleName())
                .description(role.getDescription())
                .isSystemAdmin(isSystemAdmin)
                .userCount(userCount)
                .permissions(permissionGroups)
                .build();
    }

    private String normalizeDescription(String description) {
        if (description == null || description.isBlank()) {
            return null;
        }
        return description.trim();
    }

    private void recordAudit(String actorUsername, String action, Long entityId, String details) {
        User actor = (actorUsername == null || actorUsername.isBlank())
                ? null
                : userRepository.findActiveByUsernameIgnoreCase(actorUsername).orElse(null);

        auditLogRepository.save(
                AuditLog.builder()
                        .user(actor)
                        .action(action)
                        .entityType("role")
                        .entityId(entityId)
                        .details(details)
                        .build()
        );
    }
}
