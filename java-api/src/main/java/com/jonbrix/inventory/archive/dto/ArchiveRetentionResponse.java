package com.jonbrix.inventory.archive.dto;

import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class ArchiveRetentionResponse {
    private int retentionDays;
    private boolean autoDeleteEnabled;
}
