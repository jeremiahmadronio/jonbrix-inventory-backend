package com.jonbrix.inventory.shared.notification.dto;

import lombok.Builder;
import lombok.Getter;

/** Total and unread notification counts for the header badge and filter tabs. */
@Getter
@Builder
public class NotificationCountResponse {

    private long totalCount;
    private long unreadCount;
}
