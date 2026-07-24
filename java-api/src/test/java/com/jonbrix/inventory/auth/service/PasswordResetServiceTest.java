package com.jonbrix.inventory.auth.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import org.mockito.Mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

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
import com.jonbrix.inventory.shared.exception.TooManyRequestsException;
import com.jonbrix.inventory.shared.mail.EmailService;
import com.jonbrix.inventory.shared.settings.service.SystemSettingsService;

@ExtendWith(MockitoExtension.class)
class PasswordResetServiceTest {

    @Mock
    private UserRepository userRepository;
    @Mock
    private PasswordResetCodeRepository passwordResetCodeRepository;
    @Mock
    private AuditRecorder auditRecorder;
    @Mock
    private EmailService emailService;
    @Mock
    private SystemSettingsService systemSettingsService;

    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    private PasswordResetService service;
    private User user;

    @BeforeEach
    void setUp() {
        PasswordPolicy passwordPolicy = new PasswordPolicy(systemSettingsService, passwordEncoder);
        service = new PasswordResetService(
                userRepository,
                passwordResetCodeRepository,
                passwordEncoder,
                emailService,
                passwordPolicy,
                auditRecorder
        );

        user = User.builder()
                .userId(1L)
                .username("juan")
                .fullName("Juan Dela Cruz")
                .email("juan@example.com")
                .passwordHash(passwordEncoder.encode("OldPass123!"))
                .isActive(true)
                .isLocked(false)
                .build();
    }

    private ForgotPasswordRequest forgotRequest(String username, String email) {
        return ForgotPasswordRequest.builder().username(username).email(email).build();
    }

    private VerifyResetCodeRequest verifyRequest(String code) {
        return VerifyResetCodeRequest.builder()
                .username("juan")
                .email("juan@example.com")
                .code(code)
                .build();
    }

    @Test
    void requestResetCode_unknownUser_isSilentAndSendsNothing() {
        when(userRepository.findLiveByUsernameIgnoreCase(anyString())).thenReturn(Optional.empty());

        service.requestResetCode(forgotRequest("ghost", "ghost@example.com"), "10.0.0.1");

        verify(passwordResetCodeRepository, never()).save(any());
        verify(emailService, never()).sendPasswordResetCodeEmail(anyString(), anyString(), anyString());
    }

    @Test
    void requestResetCode_emailMismatch_isSilentAndSendsNothing() {
        when(userRepository.findLiveByUsernameIgnoreCase(anyString())).thenReturn(Optional.of(user));

        service.requestResetCode(forgotRequest("juan", "someone-else@example.com"), "10.0.0.2");

        verify(passwordResetCodeRepository, never()).save(any());
        verify(emailService, never()).sendPasswordResetCodeEmail(anyString(), anyString(), anyString());
    }

    @Test
    void requestResetCode_validRequest_savesCodeAndSendsEmail() {
        when(userRepository.findLiveByUsernameIgnoreCase(anyString())).thenReturn(Optional.of(user));
        when(passwordResetCodeRepository.countByUser_UserIdAndCreatedAtAfter(anyLong(), any()))
                .thenReturn(0L);
        when(passwordResetCodeRepository.findByUser_UserIdAndUsedAtIsNull(1L)).thenReturn(List.of());

        service.requestResetCode(forgotRequest("juan", "juan@example.com"), "10.0.0.3");

        verify(passwordResetCodeRepository).save(any(PasswordResetCode.class));
        verify(emailService).sendPasswordResetCodeEmail(eq("juan@example.com"), anyString(), anyString());
    }

    @Test
    void requestResetCode_accountRateLimit_throwsTooManyRequests() {
        when(userRepository.findLiveByUsernameIgnoreCase(anyString())).thenReturn(Optional.of(user));
        when(passwordResetCodeRepository.countByUser_UserIdAndCreatedAtAfter(anyLong(), any()))
                .thenReturn(3L);

        assertThrows(
                TooManyRequestsException.class,
                () -> service.requestResetCode(forgotRequest("juan", "juan@example.com"), "10.0.0.4")
        );
        verify(emailService, never()).sendPasswordResetCodeEmail(anyString(), anyString(), anyString());
    }

    @Test
    void requestResetCode_ipRateLimit_throwsAfterThreeRequestsFromSameIp() {
        // The IP limit is enforced before any user lookup, so unknown users still count.
        service.requestResetCode(forgotRequest("a", "a@example.com"), "9.9.9.9");
        service.requestResetCode(forgotRequest("b", "b@example.com"), "9.9.9.9");
        service.requestResetCode(forgotRequest("c", "c@example.com"), "9.9.9.9");

        assertThrows(
                TooManyRequestsException.class,
                () -> service.requestResetCode(forgotRequest("d", "d@example.com"), "9.9.9.9")
        );
    }

    @Test
    void verifyResetCode_expiredCode_throwsGenericError() {
        when(userRepository.findLiveByUsernameIgnoreCase(anyString())).thenReturn(Optional.of(user));
        PasswordResetCode row = PasswordResetCode.builder()
                .user(user)
                .codeHash(passwordEncoder.encode("123456"))
                .expiresAt(OffsetDateTime.now().minusMinutes(1))
                .build();
        when(passwordResetCodeRepository
                .findFirstByUser_UserIdAndUsedAtIsNullAndResetTokenHashIsNullOrderByCreatedAtDesc(1L))
                .thenReturn(Optional.of(row));

        BadRequestException ex = assertThrows(
                BadRequestException.class,
                () -> service.verifyResetCode(verifyRequest("123456"))
        );
        assertEquals(PasswordResetService.GENERIC_CODE_ERROR, ex.getMessage());
    }

    @Test
    void verifyResetCode_wrongCodeFiveTimes_invalidatesCode() {
        when(userRepository.findLiveByUsernameIgnoreCase(anyString())).thenReturn(Optional.of(user));
        PasswordResetCode row = PasswordResetCode.builder()
                .user(user)
                .codeHash(passwordEncoder.encode("123456"))
                .expiresAt(OffsetDateTime.now().plusMinutes(10))
                .build();
        when(passwordResetCodeRepository
                .findFirstByUser_UserIdAndUsedAtIsNullAndResetTokenHashIsNullOrderByCreatedAtDesc(1L))
                .thenReturn(Optional.of(row));

        for (int attempt = 1; attempt <= 4; attempt++) {
            BadRequestException ex = assertThrows(
                    BadRequestException.class,
                    () -> service.verifyResetCode(verifyRequest("000000"))
            );
            assertEquals(PasswordResetService.GENERIC_CODE_ERROR, ex.getMessage());
        }

        BadRequestException finalEx = assertThrows(
                BadRequestException.class,
                () -> service.verifyResetCode(verifyRequest("000000"))
        );
        assertEquals(PasswordResetService.TOO_MANY_ATTEMPTS_MESSAGE, finalEx.getMessage());
        assertNotNull(row.getUsedAt(), "Code must be invalidated after too many attempts");
    }

    @Test
    void verifyResetCode_validCode_issuesTokenAndRotatesCode() {
        when(userRepository.findLiveByUsernameIgnoreCase(anyString())).thenReturn(Optional.of(user));
        PasswordResetCode row = PasswordResetCode.builder()
                .user(user)
                .codeHash(passwordEncoder.encode("123456"))
                .expiresAt(OffsetDateTime.now().plusMinutes(10))
                .build();
        when(passwordResetCodeRepository
                .findFirstByUser_UserIdAndUsedAtIsNullAndResetTokenHashIsNullOrderByCreatedAtDesc(1L))
                .thenReturn(Optional.of(row));

        VerifyResetCodeResponse response = service.verifyResetCode(verifyRequest("123456"));

        assertNotNull(response.getResetToken());
        assertTrue(response.getExpiresInMinutes() > 0);
        assertNotNull(row.getResetTokenHash());
        assertNotNull(row.getResetTokenExpiresAt());
        assertFalse(
                passwordEncoder.matches("123456", row.getCodeHash()),
                "The verified 6-digit code must not be reusable"
        );
    }

    @Test
    void resetPassword_unknownToken_throwsGenericError() {
        when(passwordResetCodeRepository
                .findFirstByResetTokenHashAndUsedAtIsNullOrderByCreatedAtDesc(anyString()))
                .thenReturn(Optional.empty());

        ResetPasswordRequest request = ResetPasswordRequest.builder()
                .resetToken("nope")
                .newPassword("NewPass123!")
                .confirmPassword("NewPass123!")
                .build();

        BadRequestException ex = assertThrows(
                BadRequestException.class,
                () -> service.resetPassword(request)
        );
        assertEquals(PasswordResetService.GENERIC_TOKEN_ERROR, ex.getMessage());
    }

    @Test
    void resetPassword_expiredToken_throwsGenericError() {
        String token = "expired-token";
        PasswordResetCode row = PasswordResetCode.builder()
                .user(user)
                .codeHash(passwordEncoder.encode("123456"))
                .expiresAt(OffsetDateTime.now().plusMinutes(10))
                .resetTokenHash(sha256Hex(token))
                .resetTokenExpiresAt(OffsetDateTime.now().minusMinutes(1))
                .build();
        when(passwordResetCodeRepository
                .findFirstByResetTokenHashAndUsedAtIsNullOrderByCreatedAtDesc(sha256Hex(token)))
                .thenReturn(Optional.of(row));

        ResetPasswordRequest request = ResetPasswordRequest.builder()
                .resetToken(token)
                .newPassword("NewPass123!")
                .confirmPassword("NewPass123!")
                .build();

        BadRequestException ex = assertThrows(
                BadRequestException.class,
                () -> service.resetPassword(request)
        );
        assertEquals(PasswordResetService.GENERIC_TOKEN_ERROR, ex.getMessage());
    }

    @Test
    void resetPassword_validToken_resetsPasswordAndClearsSession() {
        String token = "valid-reset-token";
        user.setCurrentSessionToken("existing-session");
        user.setMustChangePassword(true);
        PasswordResetCode row = PasswordResetCode.builder()
                .user(user)
                .codeHash(passwordEncoder.encode("123456"))
                .expiresAt(OffsetDateTime.now().plusMinutes(10))
                .resetTokenHash(sha256Hex(token))
                .resetTokenExpiresAt(OffsetDateTime.now().plusMinutes(10))
                .build();
        when(passwordResetCodeRepository
                .findFirstByResetTokenHashAndUsedAtIsNullOrderByCreatedAtDesc(sha256Hex(token)))
                .thenReturn(Optional.of(row));
        when(systemSettingsService.isStrongPasswordEnforced()).thenReturn(true);

        ResetPasswordRequest request = ResetPasswordRequest.builder()
                .resetToken(token)
                .newPassword("NewPass123!")
                .confirmPassword("NewPass123!")
                .build();

        service.resetPassword(request);

        assertTrue(passwordEncoder.matches("NewPass123!", user.getPasswordHash()));
        assertFalse(passwordEncoder.matches("OldPass123!", user.getPasswordHash()), "Old password must stop working");
        assertFalse(user.getMustChangePassword());
        assertNull(user.getCurrentSessionToken());
        assertNotNull(row.getUsedAt(), "Reset token must be single-use");
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm is not available", ex);
        }
    }
}
