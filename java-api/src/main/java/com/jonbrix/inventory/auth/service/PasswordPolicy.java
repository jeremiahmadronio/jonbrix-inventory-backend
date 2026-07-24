package com.jonbrix.inventory.auth.service;

import com.jonbrix.inventory.shared.exception.BadRequestException;
import com.jonbrix.inventory.shared.settings.service.SystemSettingsService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

/**
 * Single source of truth for new-password rules (strength, confirmation, and
 * "must differ from the current password") shared by the change-password and
 * password-reset flows.
 */
@Service
@RequiredArgsConstructor
public class PasswordPolicy {

    private final SystemSettingsService systemSettingsService;
    private final PasswordEncoder passwordEncoder;

    /**
     * Ensures a proposed password is acceptable, throwing a
     * {@link BadRequestException} when it is not. When strong passwords are
     * enforced it must contain upper/lower case, a digit, and a special
     * character; otherwise only a minimum length applies. The confirmation must
     * match and, when a current hash is supplied, the new password must differ
     * from it.
     *
     * @param newPassword     the proposed password
     * @param confirmPassword the repeated password, which must match
     * @param currentHash     the user's current BCrypt hash, or {@code null} to skip the "must differ" check
     */
    public void validateNewPassword(String newPassword, String confirmPassword, String currentHash) {
        if (systemSettingsService.isStrongPasswordEnforced()) {
            validateStrongPassword(newPassword);
        } else if (newPassword == null || newPassword.length() < 6) {
            throw new BadRequestException("Password must be at least 6 characters.");
        }

        if (!newPassword.equals(confirmPassword)) {
            throw new BadRequestException("New password and confirmation do not match.");
        }
        if (currentHash != null && passwordEncoder.matches(newPassword, currentHash)) {
            throw new BadRequestException("New password must be different from your current password.");
        }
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
}
