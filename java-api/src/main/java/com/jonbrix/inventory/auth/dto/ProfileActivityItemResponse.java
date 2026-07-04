package com.jonbrix.inventory.auth.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.OffsetDateTime;

@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProfileActivityItemResponse {

    private Long logId;
    private String action;
    private String details;
    private OffsetDateTime createdAt;
}
