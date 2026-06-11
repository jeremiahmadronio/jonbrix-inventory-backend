package com.jonbrix.inventory.auth.seed;

import com.jonbrix.inventory.auth.model.Permission;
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

    private static final List<String> ALL_ACTIONS = List.of("View", "Add", "Edit", "Delete", "Export");
    private static final List<String> ALL_MODULES = List.of(
            "Dashboard",
            "Sales",
            "Mechanic Services",
            "Inventory",
            "Products",
            "Suppliers",
            "Orders",
            "Forecasting",
            "Stock Prediction",
            "Reports",
            "Archive",
            "User Management",
            "Role Permissions",
            "Audit Log",
            "Supplier Return"
    );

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
        Map<String, Permission> permissionIndex = ensurePermissions();
        Role adminRole = ensureDefaultRoles(permissionIndex);
        seedRootAdmin(adminRole);
    }

    private Map<String, Permission> ensurePermissions() {
        Map<String, Permission> index = new HashMap<>();
        for (Permission existing : permissionRepository.findAll()) {
            index.put(permissionKey(existing.getModuleName(), existing.getActionName()), existing);
        }

        for (String moduleName : ALL_MODULES) {
            for (String actionName : ALL_ACTIONS) {
                String key = permissionKey(moduleName, actionName);
                if (!index.containsKey(key)) {
                    Permission saved = permissionRepository.save(
                            Permission.builder()
                                    .moduleName(moduleName)
                                    .actionName(actionName)
                                    .build()
                    );
                    index.put(key, saved);
                }
            }
        }
        return index;
    }

    private Role ensureDefaultRoles(Map<String, Permission> permissionIndex) {
        Role adminRole = ensureRole(
                "Administrator",
                "Full system access across all modules",
                buildAllPermissions(permissionIndex),
                true
        );

        ensureRole(
                "Manager",
                "Store operations, inventory, orders, and reporting",
                buildRolePermissions(permissionIndex, Map.ofEntries(
                        Map.entry("Dashboard", List.of("View", "Export")),
                        Map.entry("Sales", List.of("View", "Add", "Edit", "Export")),
                        Map.entry("Mechanic Services", List.of("View", "Add", "Edit", "Export")),
                        Map.entry("Inventory", List.of("View", "Add", "Edit", "Export")),
                        Map.entry("Products", List.of("View", "Add", "Edit", "Export")),
                        Map.entry("Suppliers", List.of("View", "Add", "Edit", "Export")),
                        Map.entry("Orders", List.of("View", "Add", "Edit", "Export")),
                        Map.entry("Reports", List.of("View", "Export")),
                        Map.entry("Forecasting", List.of("View", "Export")),
                        Map.entry("Stock Prediction", List.of("View", "Export")),
                        Map.entry("Archive", List.of("View")),
                        Map.entry("Supplier Return", List.of("View", "Add", "Edit", "Export")),
                        Map.entry("Audit Log", List.of("View", "Export"))
                )),
                false
        );

        ensureRole(
                "Sales Staff",
                "Sales, product lookup, and stock viewing",
                buildRolePermissions(permissionIndex, Map.of(
                        "Dashboard", List.of("View"),
                        "Sales", List.of("View", "Add"),
                        "Mechanic Services", List.of("View", "Add"),
                        "Inventory", List.of("View"),
                        "Products", List.of("View"),
                        "Supplier Return", List.of("View", "Add")
                )),
                false
        );

        ensureRole(
                "Cashier",
                "POS sales terminal access",
                buildRolePermissions(permissionIndex, Map.of(
                        "Sales", List.of("View", "Add")
                )),
                false
        );

        return adminRole;
    }

    private Role ensureRole(
            String roleName,
            String description,
            Set<Permission> targetPermissions,
            boolean syncExistingPermissions
    ) {
        return roleRepository.findByRoleNameIgnoreCaseWithPermissions(roleName)
                .map(existing -> {
                    if (syncExistingPermissions && existing.getPermissions().size() < targetPermissions.size()) {
                        existing.getPermissions().addAll(targetPermissions);
                        return roleRepository.save(existing);
                    }
                    return existing;
                })
                .orElseGet(() -> roleRepository.save(
                        Role.builder()
                                .roleName(roleName)
                                .description(description)
                                .permissions(targetPermissions)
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

    private Set<Permission> buildAllPermissions(Map<String, Permission> index) {
        return new HashSet<>(index.values());
    }

    private Set<Permission> buildRolePermissions(
            Map<String, Permission> index,
            Map<String, List<String>> matrix
    ) {
        Set<Permission> result = new HashSet<>();
        for (Map.Entry<String, List<String>> entry : matrix.entrySet()) {
            for (String action : entry.getValue()) {
                Permission p = index.get(permissionKey(entry.getKey(), action));
                if (p != null) {
                    result.add(p);
                }
            }
        }
        return result;
    }

    private String permissionKey(String moduleName, String actionName) {
        return moduleName + "::" + actionName;
    }
}
