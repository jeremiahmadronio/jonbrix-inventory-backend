package com.jonbrix.inventory.auth.controller;

import com.jonbrix.inventory.auth.dto.AuthUserResponse;
import com.jonbrix.inventory.auth.dto.DisableMfaRequest;
import com.jonbrix.inventory.auth.dto.EnableMfaRequest;
import com.jonbrix.inventory.auth.dto.MfaSetupResponse;
import com.jonbrix.inventory.auth.dto.ProfileResponse;
import com.jonbrix.inventory.auth.dto.UpdateAvatarRequest;
import com.jonbrix.inventory.auth.dto.UpdateProfileRequest;
import com.jonbrix.inventory.auth.service.ProfileService;
import com.jonbrix.inventory.shared.dto.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoints under {@code /api/profile} for the signed-in user: viewing and
 * editing their profile and avatar, and managing admin Two-Factor Authentication.
 */
@RestController
@RequestMapping("/api/profile")
@RequiredArgsConstructor
public class ProfileController {

    private final ProfileService profileService;

    /** Returns the authenticated user's profile with their recent activity. */
    @GetMapping
    public ResponseEntity<ApiResponse<ProfileResponse>> getProfile(Authentication authentication) {
        ProfileResponse profile = profileService.getProfile(authentication.getName());
        return ResponseEntity.ok(ApiResponse.ok(profile));
    }

    /** Updates the authenticated user's name, email, and address. */
    @PutMapping
    public ResponseEntity<ApiResponse<AuthUserResponse>> updateProfile(
            Authentication authentication,
            @Valid @RequestBody UpdateProfileRequest request
    ) {
        AuthUserResponse updated = profileService.updateProfile(authentication.getName(), request);
        return ResponseEntity.ok(ApiResponse.ok("Profile updated successfully", updated));
    }

    /** Sets or clears the authenticated user's profile picture. */
    @PutMapping("/avatar")
    public ResponseEntity<ApiResponse<AuthUserResponse>> updateAvatar(
            Authentication authentication,
            @RequestBody UpdateAvatarRequest request
    ) {
        AuthUserResponse updated = profileService.updateAvatar(authentication.getName(), request);
        return ResponseEntity.ok(ApiResponse.ok("Profile picture updated", updated));
    }

    /** Generates a TOTP secret and QR provisioning URI to start MFA enrollment. */
    @PostMapping("/mfa/setup")
    public ResponseEntity<ApiResponse<MfaSetupResponse>> setupMfa(Authentication authentication) {
        MfaSetupResponse setup = profileService.setupMfa(authentication.getName());
        return ResponseEntity.ok(ApiResponse.ok(setup));
    }

    /** Enables Two-Factor Authentication after validating a code. */
    @PostMapping("/mfa/enable")
    public ResponseEntity<ApiResponse<AuthUserResponse>> enableMfa(
            Authentication authentication,
            @Valid @RequestBody EnableMfaRequest request
    ) {
        AuthUserResponse updated = profileService.enableMfa(authentication.getName(), request);
        return ResponseEntity.ok(ApiResponse.ok("Two-Factor Authentication enabled", updated));
    }

    /** Disables Two-Factor Authentication after re-confirming the password. */
    @PostMapping("/mfa/disable")
    public ResponseEntity<ApiResponse<AuthUserResponse>> disableMfa(
            Authentication authentication,
            @Valid @RequestBody DisableMfaRequest request
    ) {
        AuthUserResponse updated = profileService.disableMfa(authentication.getName(), request);
        return ResponseEntity.ok(ApiResponse.ok("Two-Factor Authentication disabled", updated));
    }
}
