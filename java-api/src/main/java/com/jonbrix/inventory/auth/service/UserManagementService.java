package com.jonbrix.inventory.auth.service;

import com.jonbrix.inventory.auth.dto.UserListItemResponse;
import com.jonbrix.inventory.auth.dto.UserSummaryResponse;
import com.jonbrix.inventory.auth.model.Role;
import com.jonbrix.inventory.auth.model.User;
import com.jonbrix.inventory.auth.repository.RoleRepository;
import com.jonbrix.inventory.auth.repository.UserRepository;
import com.jonbrix.inventory.shared.dto.PagedResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

@Service
@RequiredArgsConstructor
public class UserManagementService {

    private static final ZoneId MANILA_ZONE = ZoneId.of("Asia/Manila");

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;

    @Transactional(readOnly = true)
    public UserSummaryResponse getSummary() {
        List<User> activeUsers = userRepository.findAllActiveWithRole();
        LocalDate today = LocalDate.now(MANILA_ZONE);

        long loggedInToday = activeUsers.stream()
                .filter(u -> u.getLastLoginAt() != null
                        && u.getLastLoginAt().atZoneSameInstant(MANILA_ZONE).toLocalDate().equals(today))
                .count();

        long adminUsers = activeUsers.stream()
                .filter(u -> u.getRole() != null
                        && "Administrator".equalsIgnoreCase(u.getRole().getRoleName()))
                .count();

        List<String> roleNames = roleRepository.findAllActiveWithPermissions().stream()
                .map(Role::getRoleName)
                .filter(name -> name != null && !name.isBlank())
                .sorted(String.CASE_INSENSITIVE_ORDER)
                .toList();

        return UserSummaryResponse.builder()
                .totalUsers(activeUsers.size())
                .loggedInToday(loggedInToday)
                .totalRoles(roleNames.size())
                .adminUsers(adminUsers)
                .roleNames(roleNames)
                .build();
    }

    @Transactional(readOnly = true)
    public PagedResponse<UserListItemResponse> listUsers(
            int page,
            int size,
            String roleName,
            String search
    ) {
        int safePage = Math.max(1, page);
        int safeSize = Math.min(Math.max(1, size), 100);
        String roleFilter = roleName == null || roleName.isBlank() || "ALL".equalsIgnoreCase(roleName.trim())
                ? null
                : roleName.trim();
        String query = search == null ? "" : search.trim().toLowerCase(Locale.ENGLISH);

        List<User> filtered = userRepository.findAllActiveWithRole().stream()
                .filter(u -> {
                    if (roleFilter != null) {
                        String userRole = u.getRole() != null ? u.getRole().getRoleName() : "";
                        if (!roleFilter.equalsIgnoreCase(userRole)) {
                            return false;
                        }
                    }
                    if (!query.isEmpty()) {
                        String code = formatUserCode(u);
                        String role = u.getRole() != null ? u.getRole().getRoleName() : "";
                        return containsIgnoreCase(code, query)
                                || containsIgnoreCase(u.getUsername(), query)
                                || containsIgnoreCase(u.getFullName(), query)
                                || containsIgnoreCase(u.getEmail(), query)
                                || containsIgnoreCase(role, query);
                    }
                    return true;
                })
                .sorted(Comparator.comparing(User::getUserId))
                .toList();

        long totalItems = filtered.size();
        int totalPages = Math.max(1, (int) Math.ceil((double) totalItems / safeSize));
        int fromIndex = Math.min((safePage - 1) * safeSize, filtered.size());
        int toIndex = Math.min(fromIndex + safeSize, filtered.size());

        List<UserListItemResponse> items = filtered.subList(fromIndex, toIndex).stream()
                .map(this::toListItem)
                .toList();

        return PagedResponse.<UserListItemResponse>builder()
                .items(items)
                .page(safePage)
                .size(safeSize)
                .totalItems(totalItems)
                .totalPages(totalPages)
                .build();
    }

    private UserListItemResponse toListItem(User u) {
        return UserListItemResponse.builder()
                .userId(u.getUserId())
                .userCode(formatUserCode(u))
                .username(u.getUsername())
                .fullName(u.getFullName())
                .email(u.getEmail())
                .roleId(u.getRole() != null ? u.getRole().getRoleId() : null)
                .roleName(u.getRole() != null ? u.getRole().getRoleName() : "—")
                .status("Active")
                .lastLoginAt(u.getLastLoginAt())
                .createdAt(u.getCreatedAt())
                .build();
    }

    private String formatUserCode(User u) {
        if (u.getEmployeeCode() != null && !u.getEmployeeCode().isBlank()) {
            return u.getEmployeeCode().trim();
        }
        return String.format("USR-%03d", u.getUserId());
    }

    private boolean containsIgnoreCase(String value, String queryLower) {
        return value != null && value.toLowerCase(Locale.ENGLISH).contains(queryLower);
    }
}
