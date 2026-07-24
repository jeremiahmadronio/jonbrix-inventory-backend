package com.jonbrix.inventory.auth.service;

import com.jonbrix.inventory.auth.model.User;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Single decision point for "is this the root administrator?" and "does this
 * account count as an Administrator?". Centralises the configured root username
 * and the reserved Administrator role name so the rule lives in one place.
 */
@Service
public class RootAdminResolver {

    public static final String ADMIN_ROLE_NAME = "Administrator";

    @Value("${app.auth.root-admin-username}")
    private String rootAdminUsername;

    /**
     * @return {@code true} when the user holds the configured root-admin username
     */
    public boolean isRootAdmin(User user) {
        return user != null && isRootAdminUsername(user.getUsername());
    }

    /**
     * @return {@code true} when the username matches the configured root-admin
     *         username, compared case-insensitively with whitespace trimmed
     */
    public boolean isRootAdminUsername(String username) {
        if (username == null || rootAdminUsername == null || rootAdminUsername.isBlank()) {
            return false;
        }
        return username.trim().equalsIgnoreCase(rootAdminUsername.trim());
    }

    /**
     * @return {@code true} when the user is the root admin or has the reserved
     *         {@link #ADMIN_ROLE_NAME} role
     */
    public boolean isAdminAccount(User user) {
        if (user == null) {
            return false;
        }
        return isRootAdmin(user)
                || (user.getRole() != null && ADMIN_ROLE_NAME.equalsIgnoreCase(user.getRole().getRoleName()));
    }
}
