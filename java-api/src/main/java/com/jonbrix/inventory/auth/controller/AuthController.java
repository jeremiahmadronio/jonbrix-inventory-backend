package com.jonbrix.inventory.auth.controller;

import com.jonbrix.inventory.auth.dto.AuthUserResponse;
import com.jonbrix.inventory.auth.dto.ChangePasswordRequest;
import com.jonbrix.inventory.auth.dto.LoginRequest;
import com.jonbrix.inventory.auth.dto.LoginResponse;
import com.jonbrix.inventory.auth.dto.LogoutRequest;
import com.jonbrix.inventory.auth.service.AuthService;
import com.jonbrix.inventory.shared.dto.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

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

    @GetMapping("/me")
    public ResponseEntity<ApiResponse<AuthUserResponse>> me(Authentication authentication) {
        AuthUserResponse user = authService.getCurrentUser(authentication.getName());
        return ResponseEntity.ok(ApiResponse.ok(user));
    }

    @PostMapping("/logout")
    public ResponseEntity<ApiResponse<Void>> logout(
            Authentication authentication,
            @RequestBody(required = false) LogoutRequest request
    ) {
        String reason = request != null ? request.getReason() : null;
        authService.logout(authentication.getName(), reason);
        return ResponseEntity.ok(ApiResponse.okMessage("Logged out successfully"));
    }

    @PostMapping("/heartbeat")
    public ResponseEntity<ApiResponse<Void>> heartbeat(Authentication authentication) {
        authService.heartbeat(authentication.getName());
        return ResponseEntity.ok(ApiResponse.okMessage("Session active"));
    }

    @PostMapping("/change-password")
    public ResponseEntity<ApiResponse<AuthUserResponse>> changePassword(
            Authentication authentication,
            @Valid @RequestBody ChangePasswordRequest request
    ) {
        AuthUserResponse updated = authService.changePassword(authentication.getName(), request);
        return ResponseEntity.ok(ApiResponse.ok("Password updated successfully", updated));
    }
}
