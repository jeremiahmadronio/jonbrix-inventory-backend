package com.jonbrix.inventory.auth.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AuthUserResponse {

    private Long userId;
    private String username;
    private String fullName;
    private String employeeCode;
    private String email;
    private String address;
    private String role;
    private String avatarUrl;

    @JsonProperty("isRootAdmin")
    private boolean isRootAdmin;

    private boolean mustChangePassword;
    private boolean totpEnabled;

    private Map<String, List<String>> permissions;
}
