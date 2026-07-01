package com.jonbrix.inventory.auth.service;

import com.jonbrix.inventory.auth.dto.CreateUserRequest;
import com.jonbrix.inventory.auth.dto.UpdateUserRequest;
import com.jonbrix.inventory.auth.dto.UserListItemResponse;
import com.jonbrix.inventory.auth.dto.UserSummaryResponse;
import com.jonbrix.inventory.auth.model.Role;
import com.jonbrix.inventory.auth.model.User;
import com.jonbrix.inventory.auth.repository.RoleRepository;
import com.jonbrix.inventory.auth.repository.UserRepository;
import com.jonbrix.inventory.shared.audit.model.AuditLog;
import com.jonbrix.inventory.shared.audit.repository.AuditLogRepository;
import com.jonbrix.inventory.shared.dto.PagedResponse;
import com.jonbrix.inventory.shared.exception.BadRequestException;
import com.jonbrix.inventory.shared.exception.DuplicateResourceException;
import com.jonbrix.inventory.shared.exception.ForbiddenException;
import com.jonbrix.inventory.shared.exception.ResourceNotFoundException;
import com.jonbrix.inventory.shared.mail.EmailService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

@Service
@RequiredArgsConstructor
public class UserManagementService {

    private static final ZoneId MANILA_ZONE = ZoneId.of("Asia/Manila");
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final String UPPER_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ";
    private static final String LOWER_CHARS = "abcdefghijkmnopqrstuvwxyz";
    private static final String DIGIT_CHARS = "23456789";
    private static final String SYMBOL_CHARS = "@#$%&*!?";
    private static final String ALL_TEMP_CHARS = UPPER_CHARS + LOWER_CHARS + DIGIT_CHARS + SYMBOL_CHARS;

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final AuditLogRepository auditLogRepository;
    private final PasswordEncoder passwordEncoder;
    private final EmailService emailService;

    @Value("${app.auth.root-admin-username}")
    private String rootAdminUsername;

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
                        && "Administrator".equalsIgnoreCase(u.getRole().getRoleName()))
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
        String temporaryPassword = generateTemporaryPassword();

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

        recordAudit(
                actorUsername,
                "CREATE_USER",
                saved.getUserId(),
                "Created user '" + saved.getUsername() + "' (" + saved.getFullName() + ") with role '" + role.getRoleName() + "' and emailed temporary password"
        );

        return toListItem(saved);
    }

    private String generateTemporaryPassword() {
        List<Character> chars = new ArrayList<>(12);
        chars.add(UPPER_CHARS.charAt(SECURE_RANDOM.nextInt(UPPER_CHARS.length())));
        chars.add(UPPER_CHARS.charAt(SECURE_RANDOM.nextInt(UPPER_CHARS.length())));
        chars.add(LOWER_CHARS.charAt(SECURE_RANDOM.nextInt(LOWER_CHARS.length())));
        chars.add(LOWER_CHARS.charAt(SECURE_RANDOM.nextInt(LOWER_CHARS.length())));
        chars.add(DIGIT_CHARS.charAt(SECURE_RANDOM.nextInt(DIGIT_CHARS.length())));
        chars.add(DIGIT_CHARS.charAt(SECURE_RANDOM.nextInt(DIGIT_CHARS.length())));
        chars.add(SYMBOL_CHARS.charAt(SECURE_RANDOM.nextInt(SYMBOL_CHARS.length())));
        while (chars.size() < 12) {
            chars.add(ALL_TEMP_CHARS.charAt(SECURE_RANDOM.nextInt(ALL_TEMP_CHARS.length())));
        }
        Collections.shuffle(chars, SECURE_RANDOM);
        StringBuilder sb = new StringBuilder(chars.size());
        for (char c : chars) {
            sb.append(c);
        }
        return sb.toString();
    }

    @Transactional
    public UserListItemResponse updateUser(Long userId, UpdateUserRequest request, String actorUsername) {
        User user = userRepository.findByIdWithRole(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found."));

        if (!Boolean.TRUE.equals(user.getIsActive()) || user.getDeletedAt() != null || user.getPurgedAt() != null) {
            throw new BadRequestException("Archived or deleted users cannot be edited.");
        }

        boolean targetIsRoot = isRootAdminUsername(user.getUsername());
        boolean actorIsRoot = isRootAdminUsername(actorUsername);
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
        if (targetIsRoot && !"Administrator".equalsIgnoreCase(role.getRoleName())) {
            throw new ForbiddenException("Root administrator must keep the Administrator role.");
        }

        user.setUsername(username);
        user.setFullName(fullName);
        user.setEmail(email);
        user.setRole(role);

        User saved = userRepository.save(user);

        recordAudit(
                actorUsername,
                "UPDATE_USER",
                saved.getUserId(),
                "Updated user '" + saved.getUsername() + "' (role: " + role.getRoleName() + ")"
        );

        return toListItem(saved);
    }

    @Transactional
    public void resetPassword(Long userId, String actorUsername) {
        User user = userRepository.findByIdWithRole(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found."));

        if (!Boolean.TRUE.equals(user.getIsActive()) || user.getDeletedAt() != null || user.getPurgedAt() != null) {
            throw new BadRequestException("Cannot reset password for an archived or deleted user.");
        }
        if (isRootAdminUsername(user.getUsername()) && !isRootAdminUsername(actorUsername)) {
            throw new ForbiddenException("Only the root administrator can reset this account's password.");
        }

        String email = normalizeOptional(user.getEmail());
        if (email == null) {
            throw new BadRequestException("This user does not have an email address on file. Add an email first.");
        }

        String temporaryPassword = generateTemporaryPassword();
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

        recordAudit(
                actorUsername,
                "RESET_PASSWORD",
                user.getUserId(),
                "Reset password for user '" + user.getUsername() + "' and emailed temporary password"
        );
    }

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

        recordAudit(
                actorUsername,
                "LOCK_USER",
                saved.getUserId(),
                "Locked user account '" + saved.getUsername() + "'"
        );

        return toListItem(saved);
    }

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

        recordAudit(
                actorUsername,
                "UNLOCK_USER",
                saved.getUserId(),
                "Unlocked user account '" + saved.getUsername() + "'"
        );

        return toListItem(saved);
    }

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

        recordAudit(
                actorUsername,
                "ARCHIVE_USER",
                user.getUserId(),
                "Archived user '" + user.getUsername() + "'"
        );
    }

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

        recordAudit(
                actorUsername,
                "DELETE_USER",
                user.getUserId(),
                "Moved user '" + user.getUsername() + "' to Deleted Folder"
        );
    }

    private void validateDestructiveActionAllowed(User target, String actorUsername, String verb) {
        if (isRootAdminUsername(target.getUsername())) {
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

    private boolean isRootAdminUsername(String username) {
        if (username == null || rootAdminUsername == null || rootAdminUsername.isBlank()) {
            return false;
        }
        return username.trim().equalsIgnoreCase(rootAdminUsername.trim());
    }

    private String normalizeOptional(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    private void recordAudit(String actorUsername, String action, Long entityId, String details) {
        User actor = (actorUsername == null || actorUsername.isBlank())
                ? null
                : userRepository.findActiveByUsernameIgnoreCase(actorUsername).orElse(null);

        auditLogRepository.save(
                AuditLog.builder()
                        .user(actor)
                        .action(action)
                        .entityType("user")
                        .entityId(entityId)
                        .details(details)
                        .build()
        );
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
