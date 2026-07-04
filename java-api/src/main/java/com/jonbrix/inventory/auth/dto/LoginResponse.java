package com.jonbrix.inventory.auth.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LoginResponse {

    private String accessToken;
    private String sessionToken;
    private boolean mustChangePassword;
    private boolean totpEnabled;
    private boolean requiresTotp;
    private AuthUserResponse user;
}
