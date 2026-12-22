package com.jonbrix.inventory.shared.notification.dto;

import lombok.Builder;
import lombok.Getter;

import java.time.OffsetDateTime;

/** A single notification as returned to the signed-in user. */
@Getter
@Builder
public class NotificationResponse {

    private Long id;
    private String type;
    private String title;
    private String message;
    private String link;
    private boolean isRead;
    private OffsetDateTime createdAt;
}
