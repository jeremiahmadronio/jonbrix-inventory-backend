package com.jonbrix.inventory.auth.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class DisableMfaRequest {

    @NotBlank(message = "Current password is required to disable 2FA")
    private String currentPassword;
}
