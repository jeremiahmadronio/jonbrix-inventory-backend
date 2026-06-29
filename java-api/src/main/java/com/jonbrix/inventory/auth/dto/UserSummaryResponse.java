package com.jonbrix.inventory.auth.dto;

import lombok.Builder;
import lombok.Getter;

import java.util.List;

@Getter
@Builder
public class UserSummaryResponse {
    private long totalUsers;
    private long loggedInToday;
    private long totalRoles;
    private long adminUsers;
    private List<String> roleNames;
}
