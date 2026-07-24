package com.jonbrix.inventory.auth.service;

import com.jonbrix.inventory.auth.dto.AuthUserResponse;
import com.jonbrix.inventory.auth.dto.ChangePasswordRequest;
import com.jonbrix.inventory.auth.dto.LoginRequest;
import com.jonbrix.inventory.auth.dto.LoginResponse;
import com.jonbrix.inventory.auth.model.User;
import com.jonbrix.inventory.auth.repository.UserRepository;
import com.jonbrix.inventory.auth.service.mfa.TotpService;
import com.jonbrix.inventory.shared.audit.service.AuditRecorder;
import com.jonbrix.inventory.shared.exception.BadRequestException;
import com.jonbrix.inventory.shared.exception.DuplicateResourceException;
import com.jonbrix.inventory.shared.exception.ForbiddenException;
import com.jonbrix.inventory.shared.exception.UnauthorizedException;
import com.jonbrix.inventory.shared.security.JwtService;
import com.jonbrix.inventory.shared.settings.service.SystemSettingsService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Core authentication: credential login (by username, email, or employee code),
 * the admin-only TOTP second factor, single-active-session enforcement, session
 * heartbeat/logout, and password changes. The shared rules are delegated to
 * {@link PasswordPolicy}, {@link RootAdminResolver}, {@link AuthUserMapper}, and
 * {@link AuditRecorder}.
 */
@Service
@RequiredArgsConstructor
public class AuthService {

    private static final int MAX_FAILED_ATTEMPTS = 4;
    private static final long ACTIVE_SESSION_WINDOW_SECONDS = 60;
    private static final Pattern EMPLOYEE_CODE_PATTERN =
            Pattern.compile("^(?:EMP-?)?(\\d+)$", Pattern.CASE_INSENSITIVE);

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final TotpService totpService;
    private final SystemSettingsService systemSettingsService;
    private final PasswordPolicy passwordPolicy;
    private final RootAdminResolver rootAdminResolver;
    private final AuthUserMapper authUserMapper;
    private final AuditRecorder auditRecorder;

    /**
     * Authenticates a login request and, on success, opens a single active
     * session and returns a JWT.
     *
     * <p>An admin whose TOTP is enabled must supply a valid code, otherwise the
     * response is flagged {@code requiresTotp} so the client can prompt for it.
     * Failed attempts are counted and lock the account after
     * {@value #MAX_FAILED_ATTEMPTS}. When single-session is enabled, a second
     * device must pass {@code forceDisconnect} to take over an active session.
     *
     * @param request    the credentials, optional TOTP code, and force flag
     * @param deviceInfo a device identifier (header or User-Agent) for session tracking
     * @return the access token, session token, and mapped user
     */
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

        boolean rootAdmin = rootAdminResolver.isRootAdmin(user);
        boolean adminAccount = rootAdminResolver.isAdminAccount(user);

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

        auditRecorder.recordUserAction(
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
                .user(authUserMapper.toResponse(user))
                .build();
    }

    /**
     * Returns the mapped profile of the authenticated user.
     *
     * @param username the authenticated username
     * @throws UnauthorizedException when no such user exists
     * @throws ForbiddenException    when the account is inactive or locked
     */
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

        return authUserMapper.toResponse(user);
    }

    /**
     * Clears the user's active session and records the reason.
     *
     * @param username the authenticated username
     * @param reason   the optional logout reason; defaults to "Manual logout"
     */
    @Transactional
    public void logout(String username, String reason) {
        User user = userRepository.findActiveByUsernameIgnoreCase(username)
                .orElseThrow(() -> new UnauthorizedException("Authenticated user not found"));

        user.setCurrentSessionToken(null);
        user.setSessionLastActive(null);
        user.setSessionDeviceInfo(null);
        userRepository.save(user);

        String logoutReason = (reason != null && !reason.isBlank()) ? reason.trim() : "Manual logout";
        auditRecorder.recordUserAction(
                user,
                "LOGOUT",
                "User '" + user.getUsername() + "' logged out of the system (" + logoutReason + ")"
        );
    }

    /**
     * Refreshes the session's last-active timestamp so the single-session window
     * stays valid while the user is active.
     *
     * @param username the authenticated username
     */
    @Transactional
    public void heartbeat(String username) {
        User user = userRepository.findActiveByUsernameIgnoreCase(username)
                .orElseThrow(() -> new UnauthorizedException("Authenticated user not found"));

        user.setSessionLastActive(OffsetDateTime.now());
        userRepository.save(user);
    }

    /**
     * Changes the authenticated user's password, enforcing {@link PasswordPolicy}.
     * The current password is required unless the user is on a forced first-login
     * change.
     *
     * @param username the authenticated username
     * @param request  the current, new, and confirmation passwords
     * @return the updated profile
     */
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
        passwordPolicy.validateNewPassword(newPassword, request.getConfirmPassword(), user.getPasswordHash());

        user.setPasswordHash(passwordEncoder.encode(newPassword));
        user.setMustChangePassword(false);
        User saved = userRepository.save(user);

        auditRecorder.recordUserAction(
                saved,
                "CHANGE_PASSWORD",
                "User '" + saved.getUsername() + "' updated their password"
        );

        return authUserMapper.toResponse(saved);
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
            auditRecorder.recordUserAction(
                    user,
                    "ACCOUNT_LOCKOUT",
                    "Account locked after " + nextAttempts + " failed login attempts."
            );
        } else {
            userRepository.save(user);
            auditRecorder.recordUserAction(
                    user,
                    "FAILED_LOGIN",
                    "Failed login attempt (" + nextAttempts + "/" + MAX_FAILED_ATTEMPTS + ")"
            );
        }
    }

    private String normalizeDeviceInfo(String deviceInfo) {
        return deviceInfo == null ? "" : deviceInfo.trim();
    }
}
