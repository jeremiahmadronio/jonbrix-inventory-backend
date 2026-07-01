package com.jonbrix.inventory.auth.seed;

import com.jonbrix.inventory.auth.model.Permission;
import com.jonbrix.inventory.auth.model.PermissionCatalog;
import com.jonbrix.inventory.auth.model.Role;
import com.jonbrix.inventory.auth.model.User;
import com.jonbrix.inventory.auth.repository.PermissionRepository;
import com.jonbrix.inventory.auth.repository.RoleRepository;
import com.jonbrix.inventory.auth.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Slf4j
@Component
@RequiredArgsConstructor
public class RootAdminSeeder implements ApplicationRunner {

    private final RoleRepository roleRepository;
    private final PermissionRepository permissionRepository;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    @Value("${app.auth.root-admin-username}")
    private String rootAdminUsername;

    @Value("${app.auth.root-admin-password}")
    private String rootAdminPassword;

    @Value("${app.auth.root-admin-email}")
    private String rootAdminEmail;

    @Value("${app.auth.root-admin-employee-code}")
    private String rootAdminEmployeeCode;

    @Value("${app.auth.root-admin-full-name}")
    private String rootAdminFullName;

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        Map<String, Permission> canonicalIndex = ensurePermissions();
        Role adminRole = ensureDefaultRoles(canonicalIndex);
        seedRootAdmin(adminRole);
    }

    private Map<String, Permission> ensurePermissions() {
        Map<String, Permission> existingIndex = new HashMap<>();
        for (Permission existing : permissionRepository.findAll()) {
            existingIndex.put(
                    PermissionCatalog.key(existing.getModuleName(), existing.getActionName()),
                    existing
            );
        }

        Map<String, Permission> canonicalIndex = new HashMap<>();
        for (PermissionCatalog.ModuleDef module : PermissionCatalog.MODULES) {
            for (PermissionCatalog.ActionDef action : module.actions()) {
                String key = PermissionCatalog.key(module.id(), action.id());
                Permission permission = existingIndex.get(key);
                if (permission == null) {
                    permission = permissionRepository.save(
                            Permission.builder()
                                    .moduleName(module.id())
                                    .actionName(action.id())
                                    .build()
                    );
                }
                canonicalIndex.put(key, permission);
            }
        }
        return canonicalIndex;
    }

    private Role ensureDefaultRoles(Map<String, Permission> canonicalIndex) {
        Role adminRole = ensureRole(
                "Administrator",
                "Full system access across all modules",
                new HashSet<>(canonicalIndex.values()),
                true
        );

        ensureRole(
                "Manager",
                "Store operations, inventory, orders, forecasting, and reporting",
                buildRolePermissions(canonicalIndex, Map.ofEntries(
                        Map.entry("dashboard", List.of("sales-summary", "sales-chart", "stock-alerts", "recent-activity")),
                        Map.entry("sales", List.of("view-transactions", "cashier-logs")),
                        Map.entry("services", List.of("view-services", "manage-mechanics")),
                        Map.entry("inventory", List.of("view-stock", "adjust-stock")),
                        Map.entry("products", List.of("view-products", "create-product", "edit-product")),
                        Map.entry("suppliers", List.of("view-suppliers", "edit-supplier")),
                        Map.entry("orders", List.of("view-orders", "create-order", "receive-order")),
                        Map.entry("forecasting", List.of("view-forecasting", "view-stock-prediction")),
                        Map.entry("reports", List.of("view-reports", "export-reports"))
                )),
                false
        );

        ensureRole(
                "Cashier",
                "POS sales terminal access",
                buildRolePermissions(canonicalIndex, Map.of(
                        "dashboard", List.of("sales-summary"),
                        "pos", List.of("process-sale", "apply-discount", "manage-shift"),
                        "sales", List.of("view-transactions")
                )),
                false
        );

        ensureRole(
                "Sales Staff",
                "Sales, product lookup, and stock viewing",
                buildRolePermissions(canonicalIndex, Map.of(
                        "dashboard", List.of("sales-summary", "sales-chart", "stock-alerts"),
                        "sales", List.of("view-transactions"),
                        "inventory", List.of("view-stock"),
                        "products", List.of("view-products"),
                        "suppliers", List.of("view-suppliers"),
                        "orders", List.of("view-orders", "create-return")
                )),
                false
        );

        return adminRole;
    }

    private Role ensureRole(
            String roleName,
            String description,
            Set<Permission> targetPermissions,
            boolean forceFullSync
    ) {
        return roleRepository.findByRoleNameIgnoreCaseWithPermissions(roleName)
                .map(existing -> {
                    boolean dirty = false;

                    if (forceFullSync) {
                        if (!Boolean.TRUE.equals(existing.getIsActive())) {
                            existing.setIsActive(true);
                            dirty = true;
                        }
                        if (existing.getDeletedAt() != null) {
                            existing.setDeletedAt(null);
                            dirty = true;
                        }
                        if (existing.getPurgedAt() != null) {
                            existing.setPurgedAt(null);
                            dirty = true;
                        }
                        Set<Long> currentIds = existing.getPermissions().stream()
                                .map(Permission::getPermissionId)
                                .collect(java.util.stream.Collectors.toSet());
                        Set<Long> targetIds = targetPermissions.stream()
                                .map(Permission::getPermissionId)
                                .collect(java.util.stream.Collectors.toSet());
                        if (!currentIds.equals(targetIds)) {
                            existing.setPermissions(new HashSet<>(targetPermissions));
                            dirty = true;
                        }
                    } else {
                        boolean hasAnyCanonical = existing.getPermissions().stream()
                                .anyMatch(p -> PermissionCatalog.isCanonical(p.getModuleName(), p.getActionName()));
                        if (!hasAnyCanonical) {
                            existing.setPermissions(new HashSet<>(targetPermissions));
                            dirty = true;
                        }
                    }

                    return dirty ? roleRepository.save(existing) : existing;
                })
                .orElseGet(() -> roleRepository.save(
                        Role.builder()
                                .roleName(roleName)
                                .description(description)
                                .isActive(true)
                                .permissions(new HashSet<>(targetPermissions))
                                .build()
                ));
    }

    private void seedRootAdmin(Role adminRole) {
        String username = rootAdminUsername == null ? "" : rootAdminUsername.trim();
        String password = rootAdminPassword == null ? "" : rootAdminPassword;
        if (username.isEmpty() || password.isBlank()) {
            log.warn("Root admin seed skipped: ROOT_ADMIN_USERNAME or ROOT_ADMIN_PASSWORD is not configured.");
            return;
        }

        String email = (rootAdminEmail != null && !rootAdminEmail.isBlank()) ? rootAdminEmail.trim() : null;
        String empCode = (rootAdminEmployeeCode != null && !rootAdminEmployeeCode.isBlank())
                ? rootAdminEmployeeCode.trim()
                : null;
        String fullName = (rootAdminFullName != null && !rootAdminFullName.isBlank())
                ? rootAdminFullName.trim()
                : username;

        userRepository.findActiveByUsernameIgnoreCase(username).ifPresentOrElse(existing -> {
            boolean dirty = false;

            if (!Boolean.TRUE.equals(existing.getIsActive())) {
                existing.setIsActive(true);
                dirty = true;
            }
            if (Boolean.TRUE.equals(existing.getIsLocked())) {
                existing.setIsLocked(false);
                dirty = true;
            }
            if (existing.getFailedAttempts() == null || existing.getFailedAttempts() != 0) {
                existing.setFailedAttempts(0);
                dirty = true;
            }
            if (existing.getRole() == null || !existing.getRole().getRoleId().equals(adminRole.getRoleId())) {
                existing.setRole(adminRole);
                dirty = true;
            }
            if (email != null && !email.equalsIgnoreCase(existing.getEmail())) {
                existing.setEmail(email);
                dirty = true;
            }
            if (empCode != null && !empCode.equalsIgnoreCase(existing.getEmployeeCode())) {
                existing.setEmployeeCode(empCode);
                dirty = true;
            }
            if (existing.getPasswordHash() == null || !passwordEncoder.matches(password, existing.getPasswordHash())) {
                existing.setPasswordHash(passwordEncoder.encode(password));
                dirty = true;
            }

            if (dirty) {
                userRepository.save(existing);
                log.info("Synchronized root admin account: {}", username);
            } else {
                log.info("Verified existing root admin account: {}", username);
            }
        }, () -> {
            User rootUser = User.builder()
                    .username(username)
                    .fullName(fullName)
                    .employeeCode(empCode)
                    .email(email)
                    .passwordHash(passwordEncoder.encode(password))
                    .role(adminRole)
                    .isActive(true)
                    .mustChangePassword(false)
                    .failedAttempts(0)
                    .totpEnabled(false)
                    .build();
            userRepository.save(rootUser);
            log.info("Seeded root admin account: {}", username);
        });
    }

    private Set<Permission> buildRolePermissions(
            Map<String, Permission> index,
            Map<String, List<String>> matrix
    ) {
        Set<Permission> result = new HashSet<>();
        for (Map.Entry<String, List<String>> entry : matrix.entrySet()) {
            for (String action : entry.getValue()) {
                Permission p = index.get(PermissionCatalog.key(entry.getKey(), action));
                if (p != null) {
                    result.add(p);
                }
            }
        }
        return result;
    }
}
