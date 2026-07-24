package com.jonbrix.inventory.auth.service;

import com.jonbrix.inventory.auth.dto.PermissionModuleResponse;
import com.jonbrix.inventory.auth.dto.RolePermissionGroupDto;
import com.jonbrix.inventory.auth.dto.RoleRequest;
import com.jonbrix.inventory.auth.dto.RoleResponse;
import com.jonbrix.inventory.auth.model.Permission;
import com.jonbrix.inventory.auth.model.PermissionCatalog;
import com.jonbrix.inventory.auth.model.Role;
import com.jonbrix.inventory.auth.repository.PermissionRepository;
import com.jonbrix.inventory.auth.repository.RoleRepository;
import com.jonbrix.inventory.auth.repository.UserRepository;
import com.jonbrix.inventory.shared.audit.service.AuditRecorder;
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

/**
 * Manages roles and their permission grants: listing the permission catalog and
 * active roles, and creating, updating, archiving, or trashing roles. The
 * reserved {@link RootAdminResolver#ADMIN_ROLE_NAME} role is treated as an
 * immutable system role with full access.
 */
@Service
@RequiredArgsConstructor
public class RoleManagementService {

    private final RoleRepository roleRepository;
    private final PermissionRepository permissionRepository;
    private final UserRepository userRepository;
    private final AuditRecorder auditRecorder;

    /**
     * Returns the static permission catalog (modules and their actions) used to
     * render the role editor.
     */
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

    /**
     * Lists all active roles with their permissions and active-user counts.
     *
     * @return the active roles, ordered by id
     */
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

    /**
     * Creates a new role. The name must be unique and must not be the reserved
     * Administrator name, and at least one valid permission is required.
     *
     * @param request       the role name, description, and permission groups
     * @param actorUsername the administrator performing the action (for auditing)
     * @return the created role
     */
    @Transactional
    public RoleResponse createRole(RoleRequest request, String actorUsername) {
        String normalizedName = request.getName() == null ? "" : request.getName().trim();
        if (normalizedName.isEmpty()) {
            throw new BadRequestException("Role name is required.");
        }
        if (RootAdminResolver.ADMIN_ROLE_NAME.equalsIgnoreCase(normalizedName)) {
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
        auditRecorder.recordByActor(
                actorUsername,
                "CREATE_ROLE",
                "role",
                saved.getRoleId(),
                "Created role '" + saved.getRoleName() + "' with " + resolvedPermissions.size() + " permissions"
        );

        return toRoleResponse(saved, 0L);
    }

    /**
     * Updates an existing role's name, description, and permissions. Archived or
     * deleted roles cannot be edited, and the Administrator role is locked.
     *
     * @param roleId        the role to update
     * @param request       the new name, description, and permission groups
     * @param actorUsername the administrator performing the action (for auditing)
     * @return the updated role
     */
    @Transactional
    public RoleResponse updateRole(Long roleId, RoleRequest request, String actorUsername) {
        Role role = roleRepository.findByIdWithPermissions(roleId)
                .orElseThrow(() -> new ResourceNotFoundException("Role not found."));

        if (!Boolean.TRUE.equals(role.getIsActive()) || role.getDeletedAt() != null || role.getPurgedAt() != null) {
            throw new BadRequestException("Archived or deleted roles cannot be edited.");
        }
        if (RootAdminResolver.ADMIN_ROLE_NAME.equalsIgnoreCase(role.getRoleName())) {
            throw new ForbiddenException("Administrator role is locked and always has full access.");
        }

        String normalizedName = request.getName() == null ? "" : request.getName().trim();
        if (normalizedName.isEmpty()) {
            throw new BadRequestException("Role name is required.");
        }
        if (RootAdminResolver.ADMIN_ROLE_NAME.equalsIgnoreCase(normalizedName)) {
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

        auditRecorder.recordByActor(
                actorUsername,
                "UPDATE_ROLE",
                "role",
                saved.getRoleId(),
                "Updated role '" + previousName + "'"
                        + (previousName.equals(saved.getRoleName()) ? "" : " -> '" + saved.getRoleName() + "'")
                        + " (" + resolvedPermissions.size() + " permissions)"
        );

        return toRoleResponse(saved, activeUsers);
    }

    /**
     * Archives a role (deactivates it) so it disappears from active listings.
     * The Administrator role, already-archived roles, the actor's own role, and
     * roles still assigned to active users cannot be archived.
     *
     * @param roleId        the role to archive
     * @param actorUsername the administrator performing the action (for auditing)
     */
    @Transactional
    public void archiveRole(Long roleId, String actorUsername) {
        Role role = roleRepository.findByIdWithPermissions(roleId)
                .orElseThrow(() -> new ResourceNotFoundException("Role not found."));

        if (RootAdminResolver.ADMIN_ROLE_NAME.equalsIgnoreCase(role.getRoleName())) {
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

        auditRecorder.recordByActor(
                actorUsername,
                "ARCHIVE_ROLE",
                "role",
                role.getRoleId(),
                "Archived role '" + role.getRoleName() + "'"
        );
    }

    /**
     * Moves a role to the trash (soft delete). The Administrator role,
     * already-deleted roles, the actor's own role, and roles still assigned to
     * active users cannot be deleted.
     *
     * @param roleId        the role to delete
     * @param actorUsername the administrator performing the action (for auditing)
     */
    @Transactional
    public void trashRole(Long roleId, String actorUsername) {
        Role role = roleRepository.findByIdWithPermissions(roleId)
                .orElseThrow(() -> new ResourceNotFoundException("Role not found."));

        if (RootAdminResolver.ADMIN_ROLE_NAME.equalsIgnoreCase(role.getRoleName())) {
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

        auditRecorder.recordByActor(
                actorUsername,
                "DELETE_ROLE",
                "role",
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
        boolean isSystemAdmin = RootAdminResolver.ADMIN_ROLE_NAME.equalsIgnoreCase(role.getRoleName());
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
}
