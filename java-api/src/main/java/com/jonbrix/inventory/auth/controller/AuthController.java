package com.jonbrix.inventory.auth.controller;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.jonbrix.inventory.auth.dto.AuthUserResponse;
import com.jonbrix.inventory.auth.dto.ChangePasswordRequest;
import com.jonbrix.inventory.auth.dto.ForgotPasswordRequest;
import com.jonbrix.inventory.auth.dto.LoginRequest;
import com.jonbrix.inventory.auth.dto.LoginResponse;
import com.jonbrix.inventory.auth.dto.LogoutRequest;
import com.jonbrix.inventory.auth.dto.ResetPasswordRequest;
import com.jonbrix.inventory.auth.dto.VerifyResetCodeRequest;
import com.jonbrix.inventory.auth.dto.VerifyResetCodeResponse;
import com.jonbrix.inventory.auth.service.AuthService;
import com.jonbrix.inventory.auth.service.PasswordResetService;
import com.jonbrix.inventory.shared.dto.ApiResponse;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/**
 * REST endpoints under {@code /api/auth}: login, the current user, logout,
 * session heartbeat, password change, and the forgot/verify/reset password steps.
 */
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;
    private final PasswordResetService passwordResetService;

    @Value("${app.security.trust-forwarded-headers:false}")
    private boolean trustForwardedHeaders;

    /**
     * Authenticates the user. The device is taken from the {@code X-Device-Id}
     * header when present, otherwise from the {@code User-Agent}.
     *
     * @return the login result (tokens and user, or a {@code requiresTotp} prompt)
     */
    @PostMapping("/login")
    public ResponseEntity<ApiResponse<LoginResponse>> login(
            @Valid @RequestBody LoginRequest request,
            @RequestHeader(value = "X-Device-Id", required = false) String deviceId,
            HttpServletRequest httpRequest
    ) {
        String deviceInfo = (deviceId != null && !deviceId.isBlank())
                ? deviceId.trim()
                : httpRequest.getHeader("User-Agent");
        LoginResponse response = authService.login(request, deviceInfo);
        return ResponseEntity.ok(ApiResponse.ok("Login successful", response));
    }

    /** Returns the authenticated user's profile and permissions. */
    @GetMapping("/me")
    public ResponseEntity<ApiResponse<AuthUserResponse>> me(Authentication authentication) {
        AuthUserResponse user = authService.getCurrentUser(authentication.getName());
        return ResponseEntity.ok(ApiResponse.ok(user));
    }

    /** Ends the authenticated user's session, recording the optional reason. */
    @PostMapping("/logout")
    public ResponseEntity<ApiResponse<Void>> logout(
            Authentication authentication,
            @RequestBody(required = false) LogoutRequest request
    ) {
        String reason = request != null ? request.getReason() : null;
        authService.logout(authentication.getName(), reason);
        return ResponseEntity.ok(ApiResponse.okMessage("Logged out successfully"));
    }

    /** Keeps the authenticated user's session alive while they are active. */
    @PostMapping("/heartbeat")
    public ResponseEntity<ApiResponse<Void>> heartbeat(Authentication authentication) {
        authService.heartbeat(authentication.getName());
        return ResponseEntity.ok(ApiResponse.okMessage("Session active"));
    }

    /** Changes the authenticated user's password after re-confirming the current one. */
    @PostMapping("/change-password")
    public ResponseEntity<ApiResponse<AuthUserResponse>> changePassword(
            Authentication authentication,
            @Valid @RequestBody ChangePasswordRequest request
    ) {
        AuthUserResponse updated = authService.changePassword(authentication.getName(), request);
        return ResponseEntity.ok(ApiResponse.ok("Password updated successfully", updated));
    }

    /**
     * Starts the password reset flow. Always returns the same generic message so
     * account existence cannot be probed.
     */
    @PostMapping("/forgot-password")
    public ResponseEntity<ApiResponse<Void>> forgotPassword(
            @Valid @RequestBody ForgotPasswordRequest request,
            HttpServletRequest httpRequest
    ) {
        passwordResetService.requestResetCode(request, resolveClientIp(httpRequest));
        return ResponseEntity.ok(ApiResponse.okMessage(PasswordResetService.GENERIC_FORGOT_MESSAGE));
    }

    /** Verifies the emailed reset code and returns a single-use reset token. */
    @PostMapping("/verify-reset-code")
    public ResponseEntity<ApiResponse<VerifyResetCodeResponse>> verifyResetCode(
            @Valid @RequestBody VerifyResetCodeRequest request
    ) {
        VerifyResetCodeResponse response = passwordResetService.verifyResetCode(request);
        return ResponseEntity.ok(ApiResponse.ok(response));
    }

    /** Completes the reset by setting a new password using a valid reset token. */
    @PostMapping("/reset-password")
    public ResponseEntity<ApiResponse<Void>> resetPassword(
            @Valid @RequestBody ResetPasswordRequest request
    ) {
        passwordResetService.resetPassword(request);
        return ResponseEntity.ok(ApiResponse.okMessage("Password has been reset successfully."));
    }

    private String resolveClientIp(HttpServletRequest request) {
        if (trustForwardedHeaders) {
            String forwarded = request.getHeader("X-Forwarded-For");
            if (forwarded != null && !forwarded.isBlank()) {
                return forwarded.split(",")[0].trim();
            }
        }
        return request.getRemoteAddr();
    }
}
