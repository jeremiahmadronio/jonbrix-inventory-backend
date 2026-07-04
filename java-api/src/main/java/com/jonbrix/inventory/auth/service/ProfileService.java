package com.jonbrix.inventory.auth.service;

import com.jonbrix.inventory.auth.dto.AuthUserResponse;
import com.jonbrix.inventory.auth.dto.DisableMfaRequest;
import com.jonbrix.inventory.auth.dto.EnableMfaRequest;
import com.jonbrix.inventory.auth.dto.MfaSetupResponse;
import com.jonbrix.inventory.auth.dto.ProfileActivityItemResponse;
import com.jonbrix.inventory.auth.dto.ProfileResponse;
import com.jonbrix.inventory.auth.dto.UpdateAvatarRequest;
import com.jonbrix.inventory.auth.dto.UpdateProfileRequest;
import com.jonbrix.inventory.auth.model.User;
import com.jonbrix.inventory.auth.repository.UserRepository;
import com.jonbrix.inventory.auth.service.mfa.TotpService;
import com.jonbrix.inventory.shared.audit.model.AuditLog;
import com.jonbrix.inventory.shared.audit.repository.AuditLogRepository;
import com.jonbrix.inventory.shared.exception.BadRequestException;
import com.jonbrix.inventory.shared.exception.DuplicateResourceException;
import com.jonbrix.inventory.shared.exception.ForbiddenException;
import com.jonbrix.inventory.shared.exception.UnauthorizedException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class ProfileService {

    private static final String TOTP_ISSUER = "Jonbrix Inventory";
    private static final int RECENT_ACTIVITY_LIMIT = 6;
    private static final int MAX_AVATAR_DATA_URL_LENGTH = 2_800_000;
    private static final Pattern AVATAR_DATA_URL_PATTERN =
            Pattern.compile("^data:image/(png|jpeg|jpg|webp|gif);base64,[A-Za-z0-9+/=\\r\\n]+$", Pattern.CASE_INSENSITIVE);

    private final UserRepository userRepository;
    private final AuditLogRepository auditLogRepository;
    private final AuthService authService;
    private final TotpService totpService;
    private final PasswordEncoder passwordEncoder;

    @Transactional(readOnly = true)
    public ProfileResponse getProfile(String username) {
        User user = requireActiveUser(username);
        boolean rootAdmin = authService.isRootAdmin(user);

        List<ProfileActivityItemResponse> recentActivity = auditLogRepository
                .findRecentByUserId(user.getUserId(), PageRequest.of(0, RECENT_ACTIVITY_LIMIT))
                .stream()
                .map(this::toActivityItem)
                .toList();

        return ProfileResponse.builder()
                .user(authService.toAuthUserResponse(user, rootAdmin))
                .recentActivity(recentActivity)
                .build();
    }

    @Transactional
    public AuthUserResponse updateProfile(String username, UpdateProfileRequest request) {
        User user = requireActiveUser(username);

        String trimmedName = request.getFullName() == null ? "" : request.getFullName().trim();
        if (trimmedName.isEmpty()) {
            throw new BadRequestException("Full name cannot be empty.");
        }

        String trimmedEmail = request.getEmail() == null ? "" : request.getEmail().trim();
        if (!trimmedEmail.isEmpty()) {
            userRepository.findLiveByEmailIgnoreCase(trimmedEmail).ifPresent(existing -> {
                if (!existing.getUserId().equals(user.getUserId())) {
                    throw new DuplicateResourceException("Email address is already in use by another account.");
                }
            });
            user.setEmail(trimmedEmail);
        } else {
            user.setEmail(null);
        }

        String trimmedAddress = request.getAddress() == null ? "" : request.getAddress().trim();
        user.setFullName(trimmedName);
        user.setAddress(trimmedAddress.isEmpty() ? null : trimmedAddress);

        User saved = userRepository.save(user);
        recordAudit(saved, "UPDATE_PROFILE", "User '" + saved.getUsername() + "' updated their profile information");

        return authService.toAuthUserResponse(saved, authService.isRootAdmin(saved));
    }

    @Transactional
    public AuthUserResponse updateAvatar(String username, UpdateAvatarRequest request) {
        User user = requireActiveUser(username);

        String dataUrl = request != null && request.getAvatarDataUrl() != null
                ? request.getAvatarDataUrl().trim()
                : "";

        if (dataUrl.isEmpty()) {
            user.setAvatarUrl(null);
            User saved = userRepository.save(user);
            recordAudit(saved, "UPDATE_AVATAR", "User '" + saved.getUsername() + "' removed their profile picture");
            return authService.toAuthUserResponse(saved, authService.isRootAdmin(saved));
        }

        if (dataUrl.length() > MAX_AVATAR_DATA_URL_LENGTH) {
            throw new BadRequestException("Profile image is too large. Please upload an image under 2MB.");
        }
        if (!AVATAR_DATA_URL_PATTERN.matcher(dataUrl).matches()) {
            throw new BadRequestException("Unsupported image format. Please upload PNG, JPG, WEBP, or GIF.");
        }

        user.setAvatarUrl(dataUrl);
        User saved = userRepository.save(user);
        recordAudit(saved, "UPDATE_AVATAR", "User '" + saved.getUsername() + "' updated their profile picture");

        return authService.toAuthUserResponse(saved, authService.isRootAdmin(saved));
    }

    @Transactional(readOnly = true)
    public MfaSetupResponse setupMfa(String username) {
        User user = requireAdminUser(username);

        String secret = totpService.generateSecret();
        String accountName = (user.getEmail() != null && !user.getEmail().isBlank())
                ? user.getEmail().trim()
                : user.getUsername();
        String otpauthUrl = totpService.buildOtpAuthUri(TOTP_ISSUER, accountName, secret);

        return MfaSetupResponse.builder()
                .secret(secret)
                .otpauthUrl(otpauthUrl)
                .issuer(TOTP_ISSUER)
                .accountName(accountName)
                .build();
    }

    @Transactional
    public AuthUserResponse enableMfa(String username, EnableMfaRequest request) {
        User user = requireAdminUser(username);

        String secret = request.getSecret() == null ? "" : request.getSecret().trim().toUpperCase();
        String code = request.getCode() == null ? "" : request.getCode().trim();

        if (!totpService.verifyCode(secret, code)) {
            throw new BadRequestException("Invalid 6-digit authentication code. Please check your authenticator app and try again.");
        }

        user.setTotpSecret(secret);
        user.setTotpEnabled(true);
        User saved = userRepository.save(user);

        recordAudit(saved, "ENABLE_2FA", "Administrator '" + saved.getUsername() + "' enabled Two-Factor Authentication (2FA)");
        return authService.toAuthUserResponse(saved, authService.isRootAdmin(saved));
    }

    @Transactional
    public AuthUserResponse disableMfa(String username, DisableMfaRequest request) {
        User user = requireAdminUser(username);

        String password = request.getCurrentPassword();
        if (password == null || password.isBlank()
                || user.getPasswordHash() == null
                || !passwordEncoder.matches(password, user.getPasswordHash())) {
            throw new BadRequestException("Current password is incorrect.");
        }

        user.setTotpEnabled(false);
        user.setTotpSecret(null);
        User saved = userRepository.save(user);

        recordAudit(saved, "DISABLE_2FA", "Administrator '" + saved.getUsername() + "' disabled Two-Factor Authentication (2FA)");
        return authService.toAuthUserResponse(saved, authService.isRootAdmin(saved));
    }

    private User requireActiveUser(String username) {
        User user = userRepository.findActiveByUsernameIgnoreCase(username)
                .orElseThrow(() -> new UnauthorizedException("Authenticated user not found"));
        if (!Boolean.TRUE.equals(user.getIsActive())) {
            throw new ForbiddenException("This account is inactive");
        }
        if (Boolean.TRUE.equals(user.getIsLocked())) {
            throw new ForbiddenException("This account is locked. Please contact your administrator.");
        }
        return user;
    }

    private User requireAdminUser(String username) {
        User user = requireActiveUser(username);
        boolean rootAdmin = authService.isRootAdmin(user);
        if (!authService.isAdminAccount(user, rootAdmin)) {
            throw new ForbiddenException("Two-Factor Authentication is only available for Administrator accounts.");
        }
        return user;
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

    private ProfileActivityItemResponse toActivityItem(AuditLog log) {
        return ProfileActivityItemResponse.builder()
                .logId(log.getLogId())
                .action(log.getAction())
                .details(log.getDetails())
                .createdAt(log.getCreatedAt())
                .build();
    }
}
