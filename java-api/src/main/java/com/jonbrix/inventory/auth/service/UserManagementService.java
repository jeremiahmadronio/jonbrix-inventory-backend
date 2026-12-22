package com.jonbrix.inventory.auth.service;

import com.jonbrix.inventory.auth.dto.CreateUserRequest;
import com.jonbrix.inventory.auth.dto.UpdateUserRequest;
import com.jonbrix.inventory.auth.dto.UserListItemResponse;
import com.jonbrix.inventory.auth.dto.UserSummaryResponse;
import com.jonbrix.inventory.auth.model.Role;
import com.jonbrix.inventory.auth.model.User;
import com.jonbrix.inventory.auth.repository.RoleRepository;
import com.jonbrix.inventory.auth.repository.UserRepository;
import com.jonbrix.inventory.shared.audit.service.AuditRecorder;
import com.jonbrix.inventory.shared.dto.PagedResponse;
import com.jonbrix.inventory.shared.exception.BadRequestException;
import com.jonbrix.inventory.shared.exception.DuplicateResourceException;
import com.jonbrix.inventory.shared.exception.ForbiddenException;
import com.jonbrix.inventory.shared.exception.ResourceNotFoundException;
import com.jonbrix.inventory.shared.mail.EmailService;
import com.jonbrix.inventory.shared.notification.service.NotificationService;
import com.jonbrix.inventory.shared.security.TemporaryPasswordGenerator;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Administrative user management: the dashboard summary, the searchable user
 * list, account creation (with an emailed temporary password), editing, password
 * resets, locking/unlocking, archiving, and trashing. The root administrator
 * account is protected from destructive actions via {@link RootAdminResolver}.
 */
@Service
@RequiredArgsConstructor
public class UserManagementService {

    private static final ZoneId MANILA_ZONE = ZoneId.of("Asia/Manila");

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final PasswordEncoder passwordEncoder;
    private final EmailService emailService;
    private final TemporaryPasswordGenerator temporaryPasswordGenerator;
    private final RootAdminResolver rootAdminResolver;
    private final AuditRecorder auditRecorder;
    private final NotificationService notificationService;

    /**
     * Builds the users dashboard summary: totals, logins today (Asia/Manila),
     * admin count, and the available role names.
     */
    @Transactional(readOnly = true)
    public UserSummaryResponse getSummary() {
        List<User> activeUsers = userRepository.findAllActiveWithRole();
        LocalDate today = LocalDate.now(MANILA_ZONE);

        long loggedInToday = activeUsers.stream()
                .filter(u -> u.getLastLoginAt() != null
                        && u.getLastLoginAt().atZoneSameInstant(MANILA_ZONE).toLocalDate().equals(today))
                .count();

        long adminUsers = activeUsers.stream()
                .filter(u -> u.getRole() != null
                        && RootAdminResolver.ADMIN_ROLE_NAME.equalsIgnoreCase(u.getRole().getRoleName()))
                .count();

        List<String> roleNames = roleRepository.findAllActiveWithPermissions().stream()
                .map(Role::getRoleName)
                .filter(name -> name != null && !name.isBlank())
                .sorted(String.CASE_INSENSITIVE_ORDER)
                .toList();

        return UserSummaryResponse.builder()
                .totalUsers(activeUsers.size())
                .loggedInToday(loggedInToday)
                .totalRoles(roleNames.size())
                .adminUsers(adminUsers)
                .roleNames(roleNames)
                .build();
    }

    /**
     * Returns a page of active users, optionally filtered by role and by a
     * free-text search across code, username, name, email, and role.
     *
     * @param page     the 1-based page number
     * @param size     the page size (capped at 100)
     * @param roleName the role to filter by, or {@code null}/"ALL" for every role
     * @param search   the search text, or {@code null} for no filtering
     * @return the matching users and paging metadata
     */
    @Transactional(readOnly = true)
    public PagedResponse<UserListItemResponse> listUsers(
            int page,
            int size,
            String roleName,
            String search
    ) {
        int safePage = Math.max(1, page);
        int safeSize = Math.min(Math.max(1, size), 100);
        String roleFilter = roleName == null || roleName.isBlank() || "ALL".equalsIgnoreCase(roleName.trim())
                ? null
                : roleName.trim();
        String query = search == null ? "" : search.trim().toLowerCase(Locale.ENGLISH);

        List<User> filtered = userRepository.findAllActiveWithRole().stream()
                .filter(u -> {
                    if (roleFilter != null) {
                        String userRole = u.getRole() != null ? u.getRole().getRoleName() : "";
                        if (!roleFilter.equalsIgnoreCase(userRole)) {
                            return false;
                        }
                    }
                    if (!query.isEmpty()) {
                        String code = formatUserCode(u);
                        String role = u.getRole() != null ? u.getRole().getRoleName() : "";
                        return containsIgnoreCase(code, query)
                                || containsIgnoreCase(u.getUsername(), query)
                                || containsIgnoreCase(u.getFullName(), query)
                                || containsIgnoreCase(u.getEmail(), query)
                                || containsIgnoreCase(role, query);
                    }
                    return true;
                })
                .sorted(Comparator.comparing(User::getUserId))
                .toList();

        long totalItems = filtered.size();
        int totalPages = Math.max(1, (int) Math.ceil((double) totalItems / safeSize));
        int fromIndex = Math.min((safePage - 1) * safeSize, filtered.size());
        int toIndex = Math.min(fromIndex + safeSize, filtered.size());

        List<UserListItemResponse> items = filtered.subList(fromIndex, toIndex).stream()
                .map(this::toListItem)
                .toList();

        return PagedResponse.<UserListItemResponse>builder()
                .items(items)
                .page(safePage)
                .size(safeSize)
                .totalItems(totalItems)
                .totalPages(totalPages)
                .build();
    }

    /**
     * Creates a new active user with a generated temporary password (which must
     * be changed on first login) and emails the credentials. Username and email
     * must be unique among live accounts.
     *
     * @param request       the new user's username, name, email, and role
     * @param actorUsername the administrator performing the action (for auditing)
     * @return the created user as a list item
     */
    @Transactional
    public UserListItemResponse createUser(CreateUserRequest request, String actorUsername) {
        String username = request.getUsername().trim();
        String fullName = request.getFullName().trim();
        String email = normalizeOptional(request.getEmail());
        if (email == null) {
            throw new BadRequestException("Email is required so the temporary password can be sent.");
        }

        userRepository.findLiveByUsernameIgnoreCase(username).ifPresent(existing -> {
            throw new DuplicateResourceException("Username '" + username + "' is already taken.");
        });

        userRepository.findLiveByEmailIgnoreCase(email).ifPresent(existing -> {
            throw new DuplicateResourceException("Email '" + email + "' is already in use.");
        });

        Role role = resolveActiveRole(request.getRoleId());
        String temporaryPassword = temporaryPasswordGenerator.generate();

        User user = User.builder()
                .username(username)
                .fullName(fullName)
                .email(email)
                .passwordHash(passwordEncoder.encode(temporaryPassword))
                .role(role)
                .isActive(true)
                .mustChangePassword(true)
                .failedAttempts(0)
                .totpEnabled(false)
                .build();

        User saved = userRepository.save(user);
        if (saved.getEmployeeCode() == null || saved.getEmployeeCode().isBlank()) {
            saved.setEmployeeCode(String.format("USR-%03d", saved.getUserId()));
            saved = userRepository.save(saved);
        }

        emailService.sendTemporaryPasswordEmail(
                saved.getEmail(),
                saved.getFullName(),
                saved.getEmployeeCode(),
                saved.getUsername(),
                role.getRoleName(),
                temporaryPassword
        );

        auditRecorder.recordByActor(
                actorUsername,
                "CREATE_USER",
                "user",
                saved.getUserId(),
                "Created user '" + saved.getUsername() + "' (" + saved.getFullName() + ") with role '" + role.getRoleName() + "' and emailed temporary password"
        );

        notificationService.notifyNewUserCreated(saved.getUsername(), role.getRoleName());

        return toListItem(saved);
    }

    /**
     * Updates a live user's username, name, email, and role. Archived or deleted
     * users cannot be edited, and the root administrator account is protected
     * (only the root admin may edit it and its username and role are fixed).
     *
     * @param userId        the user to update
     * @param request       the new username, name, email, and role
     * @param actorUsername the administrator performing the action (for auditing)
     * @return the updated user as a list item
     */
    @Transactional
    public UserListItemResponse updateUser(Long userId, UpdateUserRequest request, String actorUsername) {
        User user = userRepository.findByIdWithRole(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found."));

        if (!Boolean.TRUE.equals(user.getIsActive()) || user.getDeletedAt() != null || user.getPurgedAt() != null) {
            throw new BadRequestException("Archived or deleted users cannot be edited.");
        }

        boolean targetIsRoot = rootAdminResolver.isRootAdminUsername(user.getUsername());
        boolean actorIsRoot = rootAdminResolver.isRootAdminUsername(actorUsername);
        if (targetIsRoot && !actorIsRoot) {
            throw new ForbiddenException("Only the root administrator can edit this account.");
        }

        String username = request.getUsername().trim();
        String fullName = request.getFullName().trim();
        String email = normalizeOptional(request.getEmail());

        if (targetIsRoot && !user.getUsername().equalsIgnoreCase(username)) {
            throw new ForbiddenException("The root administrator username cannot be changed.");
        }

        userRepository.findLiveByUsernameIgnoreCase(username).ifPresent(existing -> {
            if (!existing.getUserId().equals(user.getUserId())) {
                throw new DuplicateResourceException("Username '" + username + "' is already taken.");
            }
        });

        if (email != null) {
            userRepository.findLiveByEmailIgnoreCase(email).ifPresent(existing -> {
                if (!existing.getUserId().equals(user.getUserId())) {
                    throw new DuplicateResourceException("Email '" + email + "' is already in use.");
                }
            });
        }

        Role role = resolveActiveRole(request.getRoleId());
        if (targetIsRoot && !RootAdminResolver.ADMIN_ROLE_NAME.equalsIgnoreCase(role.getRoleName())) {
            throw new ForbiddenException("Root administrator must keep the Administrator role.");
        }

        user.setUsername(username);
        user.setFullName(fullName);
        user.setEmail(email);
        user.setRole(role);

        User saved = userRepository.save(user);

        auditRecorder.recordByActor(
                actorUsername,
                "UPDATE_USER",
                "user",
                saved.getUserId(),
                "Updated user '" + saved.getUsername() + "' (role: " + role.getRoleName() + ")"
        );

        return toListItem(saved);
    }

    /**
     * Resets a user's password to a new temporary value, forces a change on next
     * login, clears their session, and emails the temporary password. Only the
     * root admin may reset the root admin account.
     *
     * @param userId        the user whose password is reset
     * @param actorUsername the administrator performing the action (for auditing)
     */
    @Transactional
    public void resetPassword(Long userId, String actorUsername) {
        User user = userRepository.findByIdWithRole(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found."));

        if (!Boolean.TRUE.equals(user.getIsActive()) || user.getDeletedAt() != null || user.getPurgedAt() != null) {
            throw new BadRequestException("Cannot reset password for an archived or deleted user.");
        }
        if (rootAdminResolver.isRootAdminUsername(user.getUsername()) && !rootAdminResolver.isRootAdminUsername(actorUsername)) {
            throw new ForbiddenException("Only the root administrator can reset this account's password.");
        }

        String email = normalizeOptional(user.getEmail());
        if (email == null) {
            throw new BadRequestException("This user does not have an email address on file. Add an email first.");
        }

        String temporaryPassword = temporaryPasswordGenerator.generate();
        user.setPasswordHash(passwordEncoder.encode(temporaryPassword));
        user.setMustChangePassword(true);
        user.setFailedAttempts(0);
        user.setCurrentSessionToken(null);
        user.setSessionLastActive(null);
        user.setSessionDeviceInfo(null);
        userRepository.save(user);

        emailService.sendPasswordResetEmail(
                email,
                user.getFullName(),
                formatUserCode(user),
                user.getUsername(),
                temporaryPassword
        );

        auditRecorder.recordByActor(
                actorUsername,
                "RESET_PASSWORD",
                "user",
                user.getUserId(),
                "Reset password for user '" + user.getUsername() + "' and emailed temporary password"
        );
    }

    /**
     * Locks a user account and clears its session. The root admin and the actor's
     * own account cannot be locked.
     *
     * @param userId        the user to lock
     * @param actorUsername the administrator performing the action (for auditing)
     * @return the updated user as a list item
     */
    @Transactional
    public UserListItemResponse lockUser(Long userId, String actorUsername) {
        User user = userRepository.findByIdWithRole(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found."));

        if (!Boolean.TRUE.equals(user.getIsActive()) || user.getDeletedAt() != null || user.getPurgedAt() != null) {
            throw new BadRequestException("Archived or deleted users cannot be locked.");
        }
        validateDestructiveActionAllowed(user, actorUsername, "lock");

        user.setIsLocked(true);
        user.setCurrentSessionToken(null);
        user.setSessionLastActive(null);
        user.setSessionDeviceInfo(null);
        User saved = userRepository.save(user);

        auditRecorder.recordByActor(
                actorUsername,
                "LOCK_USER",
                "user",
                saved.getUserId(),
                "Locked user account '" + saved.getUsername() + "'"
        );

        return toListItem(saved);
    }

    /**
     * Unlocks a user account and resets its failed-attempt counter.
     *
     * @param userId        the user to unlock
     * @param actorUsername the administrator performing the action (for auditing)
     * @return the updated user as a list item
     */
    @Transactional
    public UserListItemResponse unlockUser(Long userId, String actorUsername) {
        User user = userRepository.findByIdWithRole(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found."));

        if (!Boolean.TRUE.equals(user.getIsActive()) || user.getDeletedAt() != null || user.getPurgedAt() != null) {
            throw new BadRequestException("Archived or deleted users cannot be unlocked.");
        }

        user.setIsLocked(false);
        user.setFailedAttempts(0);
        User saved = userRepository.save(user);

        auditRecorder.recordByActor(
                actorUsername,
                "UNLOCK_USER",
                "user",
                saved.getUserId(),
                "Unlocked user account '" + saved.getUsername() + "'"
        );

        return toListItem(saved);
    }

    /**
     * Archives a user (deactivates them) and clears their session. The root admin
     * and the actor's own account cannot be archived.
     *
     * @param userId        the user to archive
     * @param actorUsername the administrator performing the action (for auditing)
     */
    @Transactional
    public void archiveUser(Long userId, String actorUsername) {
        User user = userRepository.findByIdWithRole(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found."));

        if (!Boolean.TRUE.equals(user.getIsActive()) || user.getDeletedAt() != null || user.getPurgedAt() != null) {
            throw new BadRequestException("User is already archived or deleted.");
        }
        validateDestructiveActionAllowed(user, actorUsername, "archive");

        user.setIsActive(false);
        user.setCurrentSessionToken(null);
        user.setSessionLastActive(null);
        user.setSessionDeviceInfo(null);
        userRepository.save(user);

        auditRecorder.recordByActor(
                actorUsername,
                "ARCHIVE_USER",
                "user",
                user.getUserId(),
                "Archived user '" + user.getUsername() + "'"
        );
    }

    /**
     * Moves a user to the trash (soft delete) and clears their session. The root
     * admin and the actor's own account cannot be deleted.
     *
     * @param userId        the user to delete
     * @param actorUsername the administrator performing the action (for auditing)
     */
    @Transactional
    public void trashUser(Long userId, String actorUsername) {
        User user = userRepository.findByIdWithRole(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found."));

        if (user.getDeletedAt() != null || user.getPurgedAt() != null) {
            throw new BadRequestException("User is already deleted.");
        }
        validateDestructiveActionAllowed(user, actorUsername, "delete");

        user.setIsActive(false);
        user.setDeletedAt(OffsetDateTime.now());
        user.setCurrentSessionToken(null);
        user.setSessionLastActive(null);
        user.setSessionDeviceInfo(null);
        userRepository.save(user);

        auditRecorder.recordByActor(
                actorUsername,
                "DELETE_USER",
                "user",
                user.getUserId(),
                "Moved user '" + user.getUsername() + "' to Deleted Folder"
        );
    }

    private void validateDestructiveActionAllowed(User target, String actorUsername, String verb) {
        if (rootAdminResolver.isRootAdminUsername(target.getUsername())) {
            throw new ForbiddenException("The root administrator account cannot be " + verb + "d.");
        }
        if (actorUsername != null && actorUsername.trim().equalsIgnoreCase(target.getUsername())) {
            throw new ForbiddenException("You cannot " + verb + " your own account.");
        }
    }

    private Role resolveActiveRole(Long roleId) {
        Role role = roleRepository.findByIdWithPermissions(roleId)
                .orElseThrow(() -> new ResourceNotFoundException("Selected role not found."));
        if (!Boolean.TRUE.equals(role.getIsActive()) || role.getDeletedAt() != null || role.getPurgedAt() != null) {
            throw new BadRequestException("Selected role is archived or deleted.");
        }
        return role;
    }

    private String normalizeOptional(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    private UserListItemResponse toListItem(User u) {
        boolean locked = Boolean.TRUE.equals(u.getIsLocked());
        return UserListItemResponse.builder()
                .userId(u.getUserId())
                .userCode(formatUserCode(u))
                .username(u.getUsername())
                .fullName(u.getFullName())
                .email(u.getEmail())
                .roleId(u.getRole() != null ? u.getRole().getRoleId() : null)
                .roleName(u.getRole() != null ? u.getRole().getRoleName() : "—")
                .status(locked ? "Locked" : "Active")
                .isLocked(locked)
                .lastLoginAt(u.getLastLoginAt())
                .createdAt(u.getCreatedAt())
                .build();
    }

    private String formatUserCode(User u) {
        if (u.getEmployeeCode() != null && !u.getEmployeeCode().isBlank()) {
            return u.getEmployeeCode().trim();
        }
        return String.format("USR-%03d", u.getUserId());
    }

    private boolean containsIgnoreCase(String value, String queryLower) {
        return value != null && value.toLowerCase(Locale.ENGLISH).contains(queryLower);
    }
}
