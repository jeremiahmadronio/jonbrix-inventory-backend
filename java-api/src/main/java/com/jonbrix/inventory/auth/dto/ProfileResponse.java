package com.jonbrix.inventory.auth.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.List;

@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProfileResponse {

    private AuthUserResponse user;
    private List<ProfileActivityItemResponse> recentActivity;
}
