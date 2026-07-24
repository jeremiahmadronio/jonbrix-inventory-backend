package com.jonbrix.inventory.auth.controller;

import com.jonbrix.inventory.auth.dto.PermissionModuleResponse;
import com.jonbrix.inventory.auth.dto.RoleRequest;
import com.jonbrix.inventory.auth.dto.RoleResponse;
import com.jonbrix.inventory.auth.service.RoleManagementService;
import com.jonbrix.inventory.shared.dto.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * REST endpoints under {@code /api/roles} for listing the permission catalog and
 * active roles, and for creating, updating, archiving, and deleting roles.
 */
@RestController
@RequestMapping("/api/roles")
@RequiredArgsConstructor
public class RoleController {

    private final RoleManagementService roleManagementService;

    /** Returns the permission catalog used to build the role editor. */
    @GetMapping("/permissions")
    public ResponseEntity<ApiResponse<List<PermissionModuleResponse>>> getPermissionCatalog() {
        List<PermissionModuleResponse> catalog = roleManagementService.getPermissionCatalog();
        return ResponseEntity.ok(ApiResponse.ok("Permission catalog loaded", catalog));
    }

    /** Lists all active roles with their permissions and user counts. */
    @GetMapping
    public ResponseEntity<ApiResponse<List<RoleResponse>>> listActiveRoles() {
        List<RoleResponse> roles = roleManagementService.listActiveRoles();
        return ResponseEntity.ok(ApiResponse.ok("Active roles loaded", roles));
    }

    /** Creates a new role and returns it with a {@code 201 Created} status. */
    @PostMapping
    public ResponseEntity<ApiResponse<RoleResponse>> createRole(
            @Valid @RequestBody RoleRequest request,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        RoleResponse created = roleManagementService.createRole(request, actor);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Role created successfully", created));
    }

    /** Updates an existing role's name, description, and permissions. */
    @PutMapping("/{roleId}")
    public ResponseEntity<ApiResponse<RoleResponse>> updateRole(
            @PathVariable Long roleId,
            @Valid @RequestBody RoleRequest request,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        RoleResponse updated = roleManagementService.updateRole(roleId, request, actor);
        return ResponseEntity.ok(ApiResponse.ok("Role updated successfully", updated));
    }

    /** Archives (deactivates) a role. */
    @PutMapping("/{roleId}/archive")
    public ResponseEntity<ApiResponse<Void>> archiveRole(
            @PathVariable Long roleId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        roleManagementService.archiveRole(roleId, actor);
        return ResponseEntity.ok(ApiResponse.ok("Role archived successfully", null));
    }

    /** Moves a role to the Deleted Folder (soft delete). */
    @DeleteMapping("/{roleId}")
    public ResponseEntity<ApiResponse<Void>> trashRole(
            @PathVariable Long roleId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        roleManagementService.trashRole(roleId, actor);
        return ResponseEntity.ok(ApiResponse.ok("Role moved to Deleted Folder", null));
    }
}
