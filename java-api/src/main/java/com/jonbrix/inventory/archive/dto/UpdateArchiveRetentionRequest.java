package com.jonbrix.inventory.archive.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class UpdateArchiveRetentionRequest {

    @NotNull(message = "Retention days is required")
    @Min(value = 0, message = "Retention days must be 0 or greater")
    @Max(value = 3650, message = "Retention days cannot exceed 3650")
    private Integer retentionDays;
}
