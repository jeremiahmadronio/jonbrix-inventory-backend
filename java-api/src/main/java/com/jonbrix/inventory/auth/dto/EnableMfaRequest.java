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
public class EnableMfaRequest {

    @NotBlank(message = "Setup secret is required")
    private String secret;

    @NotBlank(message = "6-digit authentication code is required")
    private String code;
}
