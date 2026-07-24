package com.jonbrix.inventory.auth.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.util.ArrayDeque;
import java.util.Base64;
import java.util.Deque;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.jonbrix.inventory.auth.dto.ForgotPasswordRequest;
import com.jonbrix.inventory.auth.dto.ResetPasswordRequest;
import com.jonbrix.inventory.auth.dto.VerifyResetCodeRequest;
import com.jonbrix.inventory.auth.dto.VerifyResetCodeResponse;
import com.jonbrix.inventory.auth.model.PasswordResetCode;
import com.jonbrix.inventory.auth.model.User;
import com.jonbrix.inventory.auth.repository.PasswordResetCodeRepository;
import com.jonbrix.inventory.auth.repository.UserRepository;
import com.jonbrix.inventory.shared.audit.service.AuditRecorder;
import com.jonbrix.inventory.shared.exception.BadRequestException;
import com.jonbrix.inventory.shared.exception.ForbiddenException;
import com.jonbrix.inventory.shared.exception.TooManyRequestsException;
import com.jonbrix.inventory.shared.mail.EmailService;

import lombok.RequiredArgsConstructor;

/**
 * Coordinates the self-service password reset flow: request a 6-digit code by
 * email, verify it, then exchange it for a short-lived single-use reset token.
 * All user-facing failures are intentionally generic so account details cannot
 * be enumerated.
 */
@Service
@RequiredArgsConstructor
public class PasswordResetService {

    private static final int CODE_TTL_MINUTES = 10;
    private static final int CODE_MAX_ATTEMPTS = 5;
    private static final int RESET_TOKEN_TTL_MINUTES = 10;
    private static final int MAX_REQUESTS_PER_WINDOW = 3;
    private static final int RATE_WINDOW_MINUTES = 15;

    public static final String GENERIC_FORGOT_MESSAGE =
            "If the details are correct, a code was sent to your email.";
    public static final String GENERIC_CODE_ERROR = "Invalid or expired code.";
    public static final String TOO_MANY_ATTEMPTS_MESSAGE =
            "Too many incorrect attempts. The code has been invalidated. Please request a new code.";
    public static final String GENERIC_TOKEN_ERROR = "Invalid or expired reset token.";
    public static final String RATE_LIMIT_MESSAGE =
            "Too many reset requests. Please try again later.";

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final UserRepository userRepository;
    private final PasswordResetCodeRepository passwordResetCodeRepository;
    private final PasswordEncoder passwordEncoder;
    private final EmailService emailService;
    private final PasswordPolicy passwordPolicy;
    private final AuditRecorder auditRecorder;

    /** In-memory sliding-window request log keyed by client IP. */
    private final Map<String, Deque<Long>> ipRequestLog = new ConcurrentHashMap<>();

    /**
     * Starts the reset flow: validates the username/email pair, rate-limits the
     * request (per IP and per account), invalidates any older codes, and emails a
     * fresh 6-digit code. Unknown details are silently ignored so accounts cannot
     * be enumerated.
     *
     * @param request  the username and email the user claims
     * @param clientIp the caller's IP, used for the sliding-window rate limit
     * @throws TooManyRequestsException when the request budget is exceeded
     */
    @Transactional
    public void requestResetCode(ForgotPasswordRequest request, String clientIp) {
        OffsetDateTime now = OffsetDateTime.now();
        enforceIpRateLimit(clientIp, now);

        String username = request.getUsername().trim();
        String email = request.getEmail().trim();

        Optional<User> maybeUser = userRepository.findLiveByUsernameIgnoreCase(username);
        if (maybeUser.isEmpty()) {
            return;
        }

        User user = maybeUser.get();
        boolean emailMatches = user.getEmail() != null
                && user.getEmail().trim().equalsIgnoreCase(email);
        boolean eligible = emailMatches
                && Boolean.TRUE.equals(user.getIsActive())
                && !Boolean.TRUE.equals(user.getIsLocked());
        if (!eligible) {
            return;
        }

        long recentRequests = passwordResetCodeRepository
                .countByUser_UserIdAndCreatedAtAfter(user.getUserId(), now.minusMinutes(RATE_WINDOW_MINUTES));
        if (recentRequests >= MAX_REQUESTS_PER_WINDOW) {
            throw new TooManyRequestsException(RATE_LIMIT_MESSAGE);
        }

        invalidateActiveCodes(user.getUserId(), now);

        String code = generateNumericCode();
        PasswordResetCode entity = PasswordResetCode.builder()
                .user(user)
                .codeHash(passwordEncoder.encode(code))
                .expiresAt(now.plusMinutes(CODE_TTL_MINUTES))
                .attempts(0)
                .build();
        passwordResetCodeRepository.save(entity);

        if (user.getEmail() != null) {
            emailService.sendPasswordResetCodeEmail(user.getEmail(), user.getFullName(), code);
        }

        auditRecorder.recordUserAction(
                user,
                "PASSWORD_RESET_CODE_REQUESTED",
                "Password reset code requested for user '" + user.getUsername() + "'"
        );
    }

    /**
     * Verifies the emailed 6-digit code and, on success, issues a short-lived
     * single-use reset token. Failed attempts are counted; too many invalidates
     * the code.
     *
     * @param request the username, email, and code to check
     * @return the reset token and its lifetime in minutes
     * @throws BadRequestException when the code is invalid, expired, or exhausted
     */
    @Transactional
    public VerifyResetCodeResponse verifyResetCode(VerifyResetCodeRequest request) {
        OffsetDateTime now = OffsetDateTime.now();
        User user = resolveMatchingUser(request.getUsername(), request.getEmail());

        PasswordResetCode row = passwordResetCodeRepository
                .findFirstByUser_UserIdAndUsedAtIsNullAndResetTokenHashIsNullOrderByCreatedAtDesc(user.getUserId())
                .orElseThrow(() -> new BadRequestException(GENERIC_CODE_ERROR));

        if (row.getExpiresAt() == null || row.getExpiresAt().isBefore(now)) {
            throw new BadRequestException(GENERIC_CODE_ERROR);
        }

        if (!passwordEncoder.matches(request.getCode(), row.getCodeHash())) {
            int attempts = (row.getAttempts() == null ? 0 : row.getAttempts()) + 1;
            row.setAttempts(attempts);
            if (attempts >= CODE_MAX_ATTEMPTS) {
                row.setUsedAt(now);
                passwordResetCodeRepository.save(row);
                throw new BadRequestException(TOO_MANY_ATTEMPTS_MESSAGE);
            }
            passwordResetCodeRepository.save(row);
            throw new BadRequestException(GENERIC_CODE_ERROR);
        }

        // Success: issue a single-use reset token and close the code step so the
        // 6-digit code can never be verified twice.
        String resetToken = generateResetToken();
        row.setResetTokenHash(sha256Hex(resetToken));
        row.setResetTokenExpiresAt(now.plusMinutes(RESET_TOKEN_TTL_MINUTES));
        row.setCodeHash(passwordEncoder.encode(generateNumericCode()));
        passwordResetCodeRepository.save(row);

        auditRecorder.recordUserAction(
                user,
                "PASSWORD_RESET_CODE_VERIFIED",
                "Password reset code verified for user '" + user.getUsername() + "'"
        );

        return VerifyResetCodeResponse.builder()
                .resetToken(resetToken)
                .expiresInMinutes(RESET_TOKEN_TTL_MINUTES)
                .build();
    }

    /**
     * Completes the flow: exchanges a valid reset token for a new password,
     * enforcing {@link PasswordPolicy}, consuming the token, and disconnecting the
     * user's current session.
     *
     * @param request the reset token plus the new and confirmation passwords
     * @throws BadRequestException  when the token is invalid or expired
     * @throws ForbiddenException   when the account is inactive
     */
    @Transactional
    public void resetPassword(ResetPasswordRequest request) {
        OffsetDateTime now = OffsetDateTime.now();
        String tokenHash = sha256Hex(request.getResetToken().trim());

        PasswordResetCode row = passwordResetCodeRepository
                .findFirstByResetTokenHashAndUsedAtIsNullOrderByCreatedAtDesc(tokenHash)
                .orElseThrow(() -> new BadRequestException(GENERIC_TOKEN_ERROR));

        if (row.getResetTokenHash() == null
                || row.getResetTokenExpiresAt() == null
                || row.getResetTokenExpiresAt().isBefore(now)
                || !constantTimeEquals(row.getResetTokenHash(), tokenHash)) {
            throw new BadRequestException(GENERIC_TOKEN_ERROR);
        }

        User user = row.getUser();
        if (!Boolean.TRUE.equals(user.getIsActive())) {
            throw new ForbiddenException("This account is inactive");
        }

        String newPassword = request.getNewPassword();
        passwordPolicy.validateNewPassword(newPassword, request.getConfirmPassword(), user.getPasswordHash());

        user.setPasswordHash(passwordEncoder.encode(newPassword));
        user.setMustChangePassword(false);
        // Invalidate the current session token so existing logins are disconnected.
        user.setCurrentSessionToken(null);
        user.setSessionLastActive(null);
        user.setSessionDeviceInfo(null);
        userRepository.save(user);

        row.setUsedAt(now);
        passwordResetCodeRepository.save(row);

        auditRecorder.recordUserAction(
                user,
                "PASSWORD_RESET",
                "Password was reset for user '" + user.getUsername() + "'"
        );
    }

    private User resolveMatchingUser(String username, String email) {
        User user = userRepository.findLiveByUsernameIgnoreCase(username.trim())
                .orElseThrow(() -> new BadRequestException(GENERIC_CODE_ERROR));

        if (user.getEmail() == null || !user.getEmail().trim().equalsIgnoreCase(email.trim())) {
            throw new BadRequestException(GENERIC_CODE_ERROR);
        }
        if (!Boolean.TRUE.equals(user.getIsActive()) || Boolean.TRUE.equals(user.getIsLocked())) {
            throw new BadRequestException(GENERIC_CODE_ERROR);
        }
        return user;
    }

    private void invalidateActiveCodes(Long userId, OffsetDateTime now) {
        List<PasswordResetCode> active = passwordResetCodeRepository.findByUser_UserIdAndUsedAtIsNull(userId);
        for (PasswordResetCode item : active) {
            item.setUsedAt(now);
        }
        if (!active.isEmpty()) {
            passwordResetCodeRepository.saveAll(active);
        }
    }

    private void enforceIpRateLimit(String clientIp, OffsetDateTime now) {
        String key = (clientIp == null || clientIp.isBlank()) ? "unknown" : clientIp;
        long cutoff = now.minusMinutes(RATE_WINDOW_MINUTES).toInstant().toEpochMilli();
        Deque<Long> timestamps = ipRequestLog.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (timestamps) {
            while (!timestamps.isEmpty() && timestamps.peekFirst() < cutoff) {
                timestamps.pollFirst();
            }
            if (timestamps.size() >= MAX_REQUESTS_PER_WINDOW) {
                throw new TooManyRequestsException(RATE_LIMIT_MESSAGE);
            }
            timestamps.addLast(now.toInstant().toEpochMilli());
        }
    }

    private String generateNumericCode() {
        return String.format("%06d", SECURE_RANDOM.nextInt(1_000_000));
    }

    private String generateResetToken() {
        byte[] bytes = new byte[32];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm is not available", ex);
        }
    }

    private boolean constantTimeEquals(String a, String b) {
        if (a == null || b == null) {
            return false;
        }
        return MessageDigest.isEqual(
                a.getBytes(StandardCharsets.UTF_8),
                b.getBytes(StandardCharsets.UTF_8)
        );
    }
}
