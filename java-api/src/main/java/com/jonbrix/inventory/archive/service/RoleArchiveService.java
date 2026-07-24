package com.jonbrix.inventory.archive.service;

import com.jonbrix.inventory.archive.dto.ArchivedRoleItemResponse;
import com.jonbrix.inventory.auth.model.PermissionCatalog;
import com.jonbrix.inventory.auth.model.Role;
import com.jonbrix.inventory.auth.repository.RoleRepository;
import com.jonbrix.inventory.shared.audit.service.AuditRecorder;
import com.jonbrix.inventory.shared.dto.PagedResponse;
import com.jonbrix.inventory.shared.exception.BadRequestException;
import com.jonbrix.inventory.shared.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * Archive lifecycle for roles. The Administrator role is protected from
 * trashing and permanent deletion.
 */
@Service
@RequiredArgsConstructor
public class RoleArchiveService {

    private static final String ADMIN_ROLE_NAME = "Administrator";

    private final RoleRepository roleRepository;
    private final ArchiveSupport support;
    private final AuditRecorder auditRecorder;

    @Transactional(readOnly = true)
    public PagedResponse<ArchivedRoleItemResponse> listArchivedRoles(
            String stage,
            int page,
            int size,
            String search
    ) {
        String normalizedStage = support.normalizeStage(stage);
        int safePage = ArchiveSupport.safePage(page);
        int safeSize = ArchiveSupport.safeSize(size);
        String query = ArchiveSupport.query(search);
        int retentionDays = support.readRetentionDays();

        List<Role> raw = "Archived".equals(normalizedStage)
                ? roleRepository.findAllArchivedWithPermissions()
                : roleRepository.findAllDeletedWithPermissions();

        List<Role> filtered = query.isEmpty()
                ? raw
                : raw.stream()
                        .filter(r -> support.containsIgnoreCase(r.getRoleName(), query)
                                || support.containsIgnoreCase(r.getDescription(), query))
                        .toList();

        long totalItems = filtered.size();
        int fromIndex = Math.min((safePage - 1) * safeSize, filtered.size());
        int toIndex = Math.min(fromIndex + safeSize, filtered.size());

        OffsetDateTime now = OffsetDateTime.now();
        List<ArchivedRoleItemResponse> items = filtered.subList(fromIndex, toIndex).stream()
                .map(r -> toArchivedRoleResponse(r, normalizedStage, retentionDays, now))
                .toList();

        return ArchiveSupport.paged(items, totalItems, safePage, safeSize);
    }

    @Transactional
    public void restoreRole(Long roleId, String actorUsername) {
        Role role = roleRepository.findByIdNotPurgedWithPermissions(roleId)
                .orElseThrow(() -> new ResourceNotFoundException("Archived or deleted role not found."));

        if (Boolean.TRUE.equals(role.getIsActive()) && role.getDeletedAt() == null) {
            throw new BadRequestException("Role is already active.");
        }

        role.setIsActive(true);
        role.setDeletedAt(null);
        roleRepository.save(role);

        auditRecorder.recordByActor(
                actorUsername,
                "RESTORE_ROLE",
                "role",
                roleId,
                "Restored role: " + role.getRoleName()
        );
    }

    @Transactional
    public void moveRoleToTrash(Long roleId, String actorUsername) {
        Role role = roleRepository.findByIdNotPurgedWithPermissions(roleId)
                .orElseThrow(() -> new ResourceNotFoundException("Archived role not found."));

        if (role.getDeletedAt() != null) {
            throw new BadRequestException("Role is already in the Deleted Folder.");
        }
        if (ADMIN_ROLE_NAME.equalsIgnoreCase(role.getRoleName())) {
            throw new BadRequestException("Administrator role cannot be moved to Deleted Folder.");
        }

        role.setIsActive(false);
        role.setDeletedAt(OffsetDateTime.now());
        roleRepository.save(role);

        auditRecorder.recordByActor(
                actorUsername,
                "TRASH_ROLE",
                "role",
                roleId,
                "Moved role to Deleted Folder: " + role.getRoleName()
        );
    }

    @Transactional
    public void moveRoleToArchive(Long roleId, String actorUsername) {
        Role role = roleRepository.findByIdNotPurgedWithPermissions(roleId)
                .orElseThrow(() -> new ResourceNotFoundException("Deleted role not found."));

        if (role.getDeletedAt() == null) {
            throw new BadRequestException("Only roles in the Deleted Folder can be moved to Archive.");
        }

        role.setIsActive(false);
        role.setDeletedAt(null);
        roleRepository.save(role);

        auditRecorder.recordByActor(
                actorUsername,
                "ARCHIVE_ROLE",
                "role",
                roleId,
                "Moved role from Deleted Folder to Archive: " + role.getRoleName()
        );
    }

    @Transactional
    public void permanentDeleteRole(Long roleId, String actorUsername) {
        Role role = roleRepository.findByIdNotPurgedWithPermissions(roleId)
                .orElseThrow(() -> new ResourceNotFoundException("Deleted role not found."));

        if (role.getDeletedAt() == null) {
            throw new BadRequestException("Only roles in the Deleted Folder can be permanently deleted.");
        }
        if (ADMIN_ROLE_NAME.equalsIgnoreCase(role.getRoleName())) {
            throw new BadRequestException("Administrator role cannot be permanently deleted.");
        }

        OffsetDateTime now = OffsetDateTime.now();
        role.setIsActive(false);
        role.setPurgedAt(now);
        roleRepository.save(role);

        auditRecorder.recordByActor(
                actorUsername,
                "PERMANENT_DELETE_ROLE",
                "role",
                roleId,
                "Permanently deleted role: " + role.getRoleName()
        );
    }

    private ArchivedRoleItemResponse toArchivedRoleResponse(
            Role r,
            String stage,
            int retentionDays,
            OffsetDateTime now
    ) {
        OffsetDateTime effectiveDeletedAt = r.getDeletedAt() != null ? r.getDeletedAt() : r.getCreatedAt();
        ArchiveSupport.RetentionInfo retention =
                ArchiveSupport.retention(stage, effectiveDeletedAt, retentionDays, now);

        int canonicalPermissionCount = r.getPermissions() == null ? 0
                : (int) r.getPermissions().stream()
                .filter(p -> PermissionCatalog.isCanonical(p.getModuleName(), p.getActionName()))
                .count();

        return ArchivedRoleItemResponse.builder()
                .roleId(r.getRoleId())
                .roleName(r.getRoleName())
                .description(r.getDescription())
                .permissionCount(canonicalPermissionCount)
                .status("Deleted".equals(stage) ? "Deleted" : "Archived")
                .createdAt(r.getCreatedAt())
                .deletedAt("Deleted".equals(stage) ? effectiveDeletedAt : null)
                .daysRemaining(retention.daysRemaining())
                .scheduledDeleteDate(retention.scheduledDeleteDate())
                .build();
    }
}
