package com.jonbrix.inventory.auth.service;

import com.jonbrix.inventory.auth.dto.AuthUserResponse;
import com.jonbrix.inventory.auth.dto.ChangePasswordRequest;
import com.jonbrix.inventory.auth.dto.LoginRequest;
import com.jonbrix.inventory.auth.dto.LoginResponse;
import com.jonbrix.inventory.auth.model.Permission;
import com.jonbrix.inventory.auth.model.PermissionCatalog;
import com.jonbrix.inventory.auth.model.User;
import com.jonbrix.inventory.auth.repository.UserRepository;
import com.jonbrix.inventory.auth.service.mfa.TotpService;
import com.jonbrix.inventory.shared.audit.model.AuditLog;
import com.jonbrix.inventory.shared.audit.repository.AuditLogRepository;
import com.jonbrix.inventory.shared.exception.BadRequestException;
import com.jonbrix.inventory.shared.exception.DuplicateResourceException;
import com.jonbrix.inventory.shared.exception.ForbiddenException;
import com.jonbrix.inventory.shared.exception.UnauthorizedException;
import com.jonbrix.inventory.shared.security.JwtService;
import com.jonbrix.inventory.shared.settings.service.SystemSettingsService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class AuthService {

    private static final int MAX_FAILED_ATTEMPTS = 4;
    private static final long ACTIVE_SESSION_WINDOW_SECONDS = 60;
    private static final Pattern EMPLOYEE_CODE_PATTERN =
            Pattern.compile("^(?:EMP-?)?(\\d+)$", Pattern.CASE_INSENSITIVE);

    private final UserRepository userRepository;
    private final AuditLogRepository auditLogRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final TotpService totpService;
    private final SystemSettingsService systemSettingsService;

    @Value("${app.auth.root-admin-username}")
    private String rootAdminUsername;

    @Transactional(noRollbackFor = {UnauthorizedException.class, ForbiddenException.class})
    public LoginResponse login(LoginRequest request, String deviceInfo) {
        String identifier = request.getUsername().trim();
        User user = findUserByIdentifier(identifier)
                .orElseThrow(() -> new UnauthorizedException("Invalid username or password"));

        if (!Boolean.TRUE.equals(user.getIsActive())) {
            throw new ForbiddenException("This account is inactive");
        }
        if (Boolean.TRUE.equals(user.getIsLocked())) {
            throw new ForbiddenException("This account is locked. Please contact your administrator.");
        }

        String storedHash = user.getPasswordHash();
        if (storedHash == null || storedHash.isBlank()
                || !passwordEncoder.matches(request.getPassword(), storedHash)) {
            handleFailedLogin(user);
            throw new UnauthorizedException("Invalid username or password");
        }

        if (user.getFailedAttempts() != null && user.getFailedAttempts() > 0) {
            user.setFailedAttempts(0);
        }

        boolean rootAdmin = isRootAdmin(user);
        boolean adminAccount = isAdminAccount(user, rootAdmin);

        // Admin-only Two-Factor Authentication (TOTP) enforcement on login
        if (adminAccount
                && Boolean.TRUE.equals(user.getTotpEnabled())
                && user.getTotpSecret() != null
                && !user.getTotpSecret().isBlank()) {
            String suppliedCode = request.getTotpCode();
            if (suppliedCode == null || suppliedCode.isBlank()) {
                return LoginResponse.builder()
                        .requiresTotp(true)
                        .totpEnabled(true)
                        .mustChangePassword(Boolean.TRUE.equals(user.getMustChangePassword()))
                        .build();
            }
            if (!totpService.verifyCode(user.getTotpSecret(), suppliedCode)) {
                throw new UnauthorizedException("Invalid 6-digit authentication code.");
            }
        }

        OffsetDateTime now = OffsetDateTime.now();
        String normalizedDevice = normalizeDeviceInfo(deviceInfo);

        // Single active session enforcement (configurable via System Settings)
        if (!rootAdmin
                && systemSettingsService.isSingleSessionEnabled()
                && !request.isForceDisconnect()
                && user.getCurrentSessionToken() != null
                && !user.getCurrentSessionToken().isBlank()
                && user.getSessionLastActive() != null) {
            long secondsSinceActive = Duration.between(user.getSessionLastActive(), now).getSeconds();
            String existingDevice = normalizeDeviceInfo(user.getSessionDeviceInfo());
            if (secondsSinceActive <= ACTIVE_SESSION_WINDOW_SECONDS
                    && !existingDevice.isBlank()
                    && !existingDevice.equals(normalizedDevice)) {
                throw new DuplicateResourceException(
                        "This account is currently active on another device. Confirm force disconnect to continue."
                );
            }
        }

        String sessionToken = UUID.randomUUID().toString();
        String roleName = user.getRole() != null ? user.getRole().getRoleName() : "USER";
        String accessToken = jwtService.generateToken(user.getUsername(), roleName);

        user.setCurrentSessionToken(sessionToken);
        user.setSessionLastActive(now);
        user.setSessionDeviceInfo(normalizedDevice);
        user.setLastLoginAt(now);
        userRepository.save(user);

        recordAudit(
                user,
                "LOGIN",
                "User '" + user.getUsername() + "' logged into the system"
        );

        return LoginResponse.builder()
                .accessToken(accessToken)
                .sessionToken(sessionToken)
                .mustChangePassword(Boolean.TRUE.equals(user.getMustChangePassword()))
                .totpEnabled(Boolean.TRUE.equals(user.getTotpEnabled()))
                .requiresTotp(false)
                .user(toAuthUserResponse(user, rootAdmin))
                .build();
    }

    @Transactional(readOnly = true)
    public AuthUserResponse getCurrentUser(String username) {
        User user = userRepository.findActiveByUsernameIgnoreCase(username)
                .orElseThrow(() -> new UnauthorizedException("Authenticated user not found"));

        if (!Boolean.TRUE.equals(user.getIsActive())) {
            throw new ForbiddenException("This account is inactive");
        }
        if (Boolean.TRUE.equals(user.getIsLocked())) {
            throw new ForbiddenException("This account is locked. Please contact your administrator.");
        }

        return toAuthUserResponse(user, isRootAdmin(user));
    }

    @Transactional
    public void logout(String username, String reason) {
        User user = userRepository.findActiveByUsernameIgnoreCase(username)
                .orElseThrow(() -> new UnauthorizedException("Authenticated user not found"));

        user.setCurrentSessionToken(null);
        user.setSessionLastActive(null);
        user.setSessionDeviceInfo(null);
        userRepository.save(user);

        String logoutReason = (reason != null && !reason.isBlank()) ? reason.trim() : "Manual logout";
        recordAudit(
                user,
                "LOGOUT",
                "User '" + user.getUsername() + "' logged out of the system (" + logoutReason + ")"
        );
    }

    @Transactional
    public void heartbeat(String username) {
        User user = userRepository.findActiveByUsernameIgnoreCase(username)
                .orElseThrow(() -> new UnauthorizedException("Authenticated user not found"));

        user.setSessionLastActive(OffsetDateTime.now());
        userRepository.save(user);
    }

    @Transactional
    public AuthUserResponse changePassword(String username, ChangePasswordRequest request) {
        User user = userRepository.findActiveByUsernameIgnoreCase(username)
                .orElseThrow(() -> new UnauthorizedException("Authenticated user not found"));

        if (!Boolean.TRUE.equals(user.getIsActive())) {
            throw new ForbiddenException("This account is inactive");
        }
        if (Boolean.TRUE.equals(user.getIsLocked())) {
            throw new ForbiddenException("This account is locked. Please contact your administrator.");
        }

        boolean isFirstLoginChange = Boolean.TRUE.equals(user.getMustChangePassword());
        if (!isFirstLoginChange) {
            if (request.getCurrentPassword() == null
                    || request.getCurrentPassword().isBlank()
                    || user.getPasswordHash() == null
                    || !passwordEncoder.matches(request.getCurrentPassword(), user.getPasswordHash())) {
                throw new BadRequestException("Current password is incorrect.");
            }
        }

        String newPassword = request.getNewPassword();
        if (systemSettingsService.isStrongPasswordEnforced()) {
            validateStrongPassword(newPassword);
        } else if (newPassword == null || newPassword.length() < 6) {
            throw new BadRequestException("Password must be at least 6 characters.");
        }

        if (!newPassword.equals(request.getConfirmPassword())) {
            throw new BadRequestException("New password and confirmation do not match.");
        }
        if (user.getPasswordHash() != null && passwordEncoder.matches(newPassword, user.getPasswordHash())) {
            throw new BadRequestException("New password must be different from your temporary password.");
        }

        user.setPasswordHash(passwordEncoder.encode(newPassword));
        user.setMustChangePassword(false);
        User saved = userRepository.save(user);

        recordAudit(
                saved,
                "CHANGE_PASSWORD",
                "User '" + saved.getUsername() + "' updated their password"
        );

        return toAuthUserResponse(saved, isRootAdmin(saved));
    }

    private void validateStrongPassword(String password) {
        if (password == null || password.length() < 8) {
            throw new BadRequestException("Password must be at least 8 characters.");
        }
        boolean hasUpper = password.chars().anyMatch(Character::isUpperCase);
        boolean hasLower = password.chars().anyMatch(Character::isLowerCase);
        boolean hasDigit = password.chars().anyMatch(Character::isDigit);
        boolean hasSpecial = password.chars().anyMatch(ch -> !Character.isLetterOrDigit(ch));
        if (!hasUpper || !hasLower || !hasDigit || !hasSpecial) {
            throw new BadRequestException(
                    "Password must include uppercase, lowercase, number, and special character."
            );
        }
    }

    private Optional<User> findUserByIdentifier(String identifier) {
        Optional<User> byUsername = userRepository.findActiveByUsernameIgnoreCase(identifier);
        if (byUsername.isPresent()) {
            return byUsername;
        }

        Optional<User> byExactCode = userRepository.findActiveByEmployeeCodeIgnoreCase(identifier);
        if (byExactCode.isPresent()) {
            return byExactCode;
        }

        Matcher matcher = EMPLOYEE_CODE_PATTERN.matcher(identifier);
        if (matcher.matches()) {
            String digits = matcher.group(1);
            Optional<User> withDash = userRepository.findActiveByEmployeeCodeIgnoreCase("EMP-" + digits);
            if (withDash.isPresent()) {
                return withDash;
            }
            Optional<User> withoutDash = userRepository.findActiveByEmployeeCodeIgnoreCase("EMP" + digits);
            if (withoutDash.isPresent()) {
                return withoutDash;
            }
        }

        return Optional.empty();
    }

    private void handleFailedLogin(User user) {
        int nextAttempts = (user.getFailedAttempts() == null ? 0 : user.getFailedAttempts()) + 1;
        user.setFailedAttempts(nextAttempts);

        if (nextAttempts >= MAX_FAILED_ATTEMPTS) {
            user.setIsLocked(true);
            user.setCurrentSessionToken(null);
            user.setSessionLastActive(null);
            user.setSessionDeviceInfo(null);
            userRepository.save(user);
            recordAudit(
                    user,
                    "ACCOUNT_LOCKOUT",
                    "Account locked after " + nextAttempts + " failed login attempts."
            );
        } else {
            userRepository.save(user);
            recordAudit(
                    user,
                    "FAILED_LOGIN",
                    "Failed login attempt (" + nextAttempts + "/" + MAX_FAILED_ATTEMPTS + ")"
            );
        }
    }

    boolean isRootAdmin(User user) {
        if (user.getUsername() == null || rootAdminUsername == null || rootAdminUsername.isBlank()) {
            return false;
        }
        String uname = user.getUsername().trim().toLowerCase();
        String configuredRoot = rootAdminUsername.trim().toLowerCase();
        return uname.equals(configuredRoot);
    }

    boolean isAdminAccount(User user, boolean rootAdmin) {
        return rootAdmin
                || (user.getRole() != null && "Administrator".equalsIgnoreCase(user.getRole().getRoleName()));
    }

    private String normalizeDeviceInfo(String deviceInfo) {
        return deviceInfo == null ? "" : deviceInfo.trim();
    }

    private void recordAudit(User user, String action, String details) {
        AuditLog log = AuditLog.builder()
                .user(user)
                .action(action)
                .entityType("user")
                .entityId(user.getUserId())
                .details(details)
                .build();
        auditLogRepository.save(log);
    }

    AuthUserResponse toAuthUserResponse(User user, boolean rootAdmin) {
        boolean isSystemAdmin = isAdminAccount(user, rootAdmin);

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
