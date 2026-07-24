package com.jonbrix.inventory.auth.controller;

import com.jonbrix.inventory.auth.dto.CreateUserRequest;
import com.jonbrix.inventory.auth.dto.UpdateUserRequest;
import com.jonbrix.inventory.auth.dto.UserListItemResponse;
import com.jonbrix.inventory.auth.dto.UserSummaryResponse;
import com.jonbrix.inventory.auth.service.UserManagementService;
import com.jonbrix.inventory.shared.dto.ApiResponse;
import com.jonbrix.inventory.shared.dto.PagedResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoints under {@code /api/users} for the admin user directory:
 * the dashboard summary, the searchable user list, and account lifecycle actions
 * (create, update, archive, reset password, lock/unlock, delete).
 */
@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
public class UserController {

    private final UserManagementService userManagementService;

    /** Returns the users dashboard summary (totals, logins today, roles). */
    @GetMapping("/summary")
    public ResponseEntity<ApiResponse<UserSummaryResponse>> getSummary() {
        return ResponseEntity.ok(ApiResponse.ok(userManagementService.getSummary()));
    }

    /** Lists users with optional role filter and free-text search, paginated. */
    @GetMapping
    public ResponseEntity<ApiResponse<PagedResponse<UserListItemResponse>>> listUsers(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(required = false) String role,
            @RequestParam(required = false) String search
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                userManagementService.listUsers(page, size, role, search)
        ));
    }

    /** Creates a new user and emails a temporary password ({@code 201 Created}). */
    @PostMapping
    public ResponseEntity<ApiResponse<UserListItemResponse>> createUser(
            @Valid @RequestBody CreateUserRequest request,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        UserListItemResponse created = userManagementService.createUser(request, actor);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("User created successfully", created));
    }

    /** Updates a user's username, name, email, and role. */
    @PutMapping("/{userId}")
    public ResponseEntity<ApiResponse<UserListItemResponse>> updateUser(
            @PathVariable Long userId,
            @Valid @RequestBody UpdateUserRequest request,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        UserListItemResponse updated = userManagementService.updateUser(userId, request, actor);
        return ResponseEntity.ok(ApiResponse.ok("User updated successfully", updated));
    }

    /** Archives (deactivates) a user. */
    @PutMapping("/{userId}/archive")
    public ResponseEntity<ApiResponse<Void>> archiveUser(
            @PathVariable Long userId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        userManagementService.archiveUser(userId, actor);
        return ResponseEntity.ok(ApiResponse.ok("User archived successfully", null));
    }

    /** Resets a user's password and emails a new temporary one. */
    @PostMapping("/{userId}/reset-password")
    public ResponseEntity<ApiResponse<Void>> resetPassword(
            @PathVariable Long userId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        userManagementService.resetPassword(userId, actor);
        return ResponseEntity.ok(ApiResponse.ok("Temporary password sent to user's email", null));
    }

    /** Locks a user account. */
    @PutMapping("/{userId}/lock")
    public ResponseEntity<ApiResponse<UserListItemResponse>> lockUser(
            @PathVariable Long userId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        UserListItemResponse updated = userManagementService.lockUser(userId, actor);
        return ResponseEntity.ok(ApiResponse.ok("User account locked", updated));
    }

    /** Unlocks a user account. */
    @PutMapping("/{userId}/unlock")
    public ResponseEntity<ApiResponse<UserListItemResponse>> unlockUser(
            @PathVariable Long userId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        UserListItemResponse updated = userManagementService.unlockUser(userId, actor);
        return ResponseEntity.ok(ApiResponse.ok("User account unlocked", updated));
    }

    /** Moves a user to the Deleted Folder (soft delete). */
    @DeleteMapping("/{userId}")
    public ResponseEntity<ApiResponse<Void>> trashUser(
            @PathVariable Long userId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        userManagementService.trashUser(userId, actor);
        return ResponseEntity.ok(ApiResponse.ok("User moved to Deleted Folder", null));
    }
}
