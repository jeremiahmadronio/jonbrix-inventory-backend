package com.jonbrix.inventory.shared.settings.controller;

import com.jonbrix.inventory.shared.dto.ApiResponse;
import com.jonbrix.inventory.shared.settings.dto.SystemSettingsResponse;
import com.jonbrix.inventory.shared.settings.dto.UpdateSystemSettingsRequest;
import com.jonbrix.inventory.shared.settings.service.SystemSettingsService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoints for reading and updating the system settings. All work is
 * delegated to {@link SystemSettingsService}.
 */
@RestController
@RequestMapping("/api/settings")
@RequiredArgsConstructor
public class SystemSettingsController {

    private final SystemSettingsService systemSettingsService;

    /** Returns the current system settings. */
    @GetMapping("/system")
    public ResponseEntity<ApiResponse<SystemSettingsResponse>> getSystemSettings() {
        return ResponseEntity.ok(ApiResponse.ok(systemSettingsService.getSettings()));
    }

    /** Updates the system settings (Root Administrator only). */
    @PutMapping("/system")
    public ResponseEntity<ApiResponse<SystemSettingsResponse>> updateSystemSettings(
            Authentication authentication,
            @Valid @RequestBody UpdateSystemSettingsRequest request
    ) {
        String username = authentication != null ? authentication.getName() : null;
        SystemSettingsResponse updated = systemSettingsService.updateSettings(username, request);
        return ResponseEntity.ok(ApiResponse.ok("Settings saved successfully", updated));
    }
}
