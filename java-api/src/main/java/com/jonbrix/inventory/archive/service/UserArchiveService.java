package com.jonbrix.inventory.archive.service;

import com.jonbrix.inventory.archive.dto.ArchivedUserItemResponse;
import com.jonbrix.inventory.auth.model.User;
import com.jonbrix.inventory.auth.repository.UserRepository;
import com.jonbrix.inventory.shared.audit.service.AuditRecorder;
import com.jonbrix.inventory.shared.dto.PagedResponse;
import com.jonbrix.inventory.shared.exception.BadRequestException;
import com.jonbrix.inventory.shared.exception.DuplicateResourceException;
import com.jonbrix.inventory.shared.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * Archive lifecycle for user accounts.
 */
@Service
@RequiredArgsConstructor
public class UserArchiveService {

    private final UserRepository userRepository;
    private final ArchiveSupport support;
    private final AuditRecorder auditRecorder;

    @Transactional(readOnly = true)
    public PagedResponse<ArchivedUserItemResponse> listArchivedUsers(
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

        List<User> raw = "Archived".equals(normalizedStage)
                ? userRepository.findAllArchivedWithRole()
                : userRepository.findAllDeletedWithRole();

        List<User> filtered = query.isEmpty()
                ? raw
                : raw.stream()
                        .filter(u -> {
                            String code = formatUserCode(u);
                            String roleName = u.getRole() != null ? u.getRole().getRoleName() : null;
                            return support.containsIgnoreCase(code, query)
                                    || support.containsIgnoreCase(u.getUsername(), query)
                                    || support.containsIgnoreCase(u.getFullName(), query)
                                    || support.containsIgnoreCase(u.getEmail(), query)
                                    || support.containsIgnoreCase(roleName, query);
                        })
                        .toList();

        long totalItems = filtered.size();
        int fromIndex = Math.min((safePage - 1) * safeSize, filtered.size());
        int toIndex = Math.min(fromIndex + safeSize, filtered.size());

        OffsetDateTime now = OffsetDateTime.now();
        List<ArchivedUserItemResponse> items = filtered.subList(fromIndex, toIndex).stream()
                .map(u -> toArchivedUserResponse(u, normalizedStage, retentionDays, now))
                .toList();

        return ArchiveSupport.paged(items, totalItems, safePage, safeSize);
    }

    @Transactional
    public void restoreUser(Long userId, String actorUsername) {
        User user = userRepository.findByIdNotPurgedWithRole(userId)
                .orElseThrow(() -> new ResourceNotFoundException("Archived or deleted user not found."));

        if (Boolean.TRUE.equals(user.getIsActive()) && user.getDeletedAt() == null) {
            throw new BadRequestException("User is already active.");
        }

        if (user.getRole() != null
                && (!Boolean.TRUE.equals(user.getRole().getIsActive())
                || user.getRole().getDeletedAt() != null
                || user.getRole().getPurgedAt() != null)) {
            throw new BadRequestException(
                    "Cannot restore user because their assigned role '"
                            + user.getRole().getRoleName()
                            + "' is archived or deleted. Restore the role first."
            );
        }

        userRepository.findLiveByUsernameIgnoreCase(user.getUsername()).ifPresent(existing -> {
            if (!existing.getUserId().equals(user.getUserId())) {
                throw new DuplicateResourceException(
                        "Cannot restore user: username '" + user.getUsername() + "' is already used by another account."
                );
            }
        });

        if (user.getEmail() != null && !user.getEmail().isBlank()) {
            userRepository.findLiveByEmailIgnoreCase(user.getEmail()).ifPresent(existing -> {
                if (!existing.getUserId().equals(user.getUserId())) {
                    throw new DuplicateResourceException(
                            "Cannot restore user: email '" + user.getEmail() + "' is already used by another account."
                    );
                }
            });
        }

        user.setIsActive(true);
        user.setDeletedAt(null);
        user.setIsLocked(false);
        user.setFailedAttempts(0);
        userRepository.save(user);

        auditRecorder.recordByActor(
                actorUsername,
                "RESTORE_USER",
                "user",
                userId,
                "Restored user account: " + user.getUsername() + " (" + user.getFullName() + ")"
        );
    }

    @Transactional
    public void moveUserToTrash(Long userId, String actorUsername) {
        User user = userRepository.findByIdNotPurgedWithRole(userId)
                .orElseThrow(() -> new ResourceNotFoundException("Archived user not found."));

        if (user.getDeletedAt() != null) {
            throw new BadRequestException("User is already in the Deleted Folder.");
        }

        user.setIsActive(false);
        user.setDeletedAt(OffsetDateTime.now());
        user.setCurrentSessionToken(null);
        user.setSessionLastActive(null);
        user.setSessionDeviceInfo(null);
        userRepository.save(user);

        auditRecorder.recordByActor(
                actorUsername,
                "TRASH_USER",
                "user",
                userId,
                "Moved user to Deleted Folder: " + user.getUsername()
        );
    }

    @Transactional
    public void moveUserToArchive(Long userId, String actorUsername) {
        User user = userRepository.findByIdNotPurgedWithRole(userId)
                .orElseThrow(() -> new ResourceNotFoundException("Deleted user not found."));

        if (user.getDeletedAt() == null) {
            throw new BadRequestException("Only users in the Deleted Folder can be moved to Archive.");
        }

        userRepository.findLiveByUsernameIgnoreCase(user.getUsername()).ifPresent(existing -> {
            if (!existing.getUserId().equals(user.getUserId())) {
                throw new DuplicateResourceException(
                        "Cannot move user to Archive: username '" + user.getUsername() + "' is already used by another account."
                );
            }
        });

        if (user.getEmail() != null && !user.getEmail().isBlank()) {
            userRepository.findLiveByEmailIgnoreCase(user.getEmail()).ifPresent(existing -> {
                if (!existing.getUserId().equals(user.getUserId())) {
                    throw new DuplicateResourceException(
                            "Cannot move user to Archive: email '" + user.getEmail() + "' is already used by another account."
                    );
                }
            });
        }

        user.setIsActive(false);
        user.setDeletedAt(null);
        userRepository.save(user);

        auditRecorder.recordByActor(
                actorUsername,
                "ARCHIVE_USER",
                "user",
                userId,
                "Moved user from Deleted Folder to Archive: " + user.getUsername()
        );
    }

    @Transactional
    public void permanentDeleteUser(Long userId, String actorUsername) {
        User user = userRepository.findByIdNotPurgedWithRole(userId)
                .orElseThrow(() -> new ResourceNotFoundException("Deleted user not found."));

        if (user.getDeletedAt() == null) {
            throw new BadRequestException("Only users in the Deleted Folder can be permanently deleted.");
        }

        OffsetDateTime now = OffsetDateTime.now();
        user.setIsActive(false);
        user.setPurgedAt(now);
        userRepository.save(user);

        auditRecorder.recordByActor(
                actorUsername,
                "PERMANENT_DELETE_USER",
                "user",
                userId,
                "Permanently deleted user account: " + user.getUsername()
        );
    }

    private ArchivedUserItemResponse toArchivedUserResponse(
            User u,
            String stage,
            int retentionDays,
            OffsetDateTime now
    ) {
        OffsetDateTime effectiveDeletedAt = u.getDeletedAt() != null ? u.getDeletedAt() : u.getCreatedAt();
        ArchiveSupport.RetentionInfo retention =
                ArchiveSupport.retention(stage, effectiveDeletedAt, retentionDays, now);

        return ArchivedUserItemResponse.builder()
                .userId(u.getUserId())
                .userCode(formatUserCode(u))
                .username(u.getUsername())
                .fullName(u.getFullName())
                .email(u.getEmail())
                .roleName(u.getRole() != null ? u.getRole().getRoleName() : "—")
                .status("Deleted".equals(stage) ? "Deleted" : "Archived")
                .createdAt(u.getCreatedAt())
                .deletedAt("Deleted".equals(stage) ? effectiveDeletedAt : null)
                .daysRemaining(retention.daysRemaining())
                .scheduledDeleteDate(retention.scheduledDeleteDate())
                .build();
    }

    private String formatUserCode(User u) {
        if (u.getEmployeeCode() != null && !u.getEmployeeCode().isBlank()) {
            return u.getEmployeeCode().trim();
        }
        return String.format("USR-%03d", u.getUserId());
    }
}
