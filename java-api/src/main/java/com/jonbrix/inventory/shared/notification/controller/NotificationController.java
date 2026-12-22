package com.jonbrix.inventory.shared.notification.controller;

import com.jonbrix.inventory.shared.dto.ApiResponse;
import com.jonbrix.inventory.shared.dto.PagedResponse;
import com.jonbrix.inventory.shared.notification.dto.NotificationCountResponse;
import com.jonbrix.inventory.shared.notification.dto.NotificationResponse;
import com.jonbrix.inventory.shared.notification.service.NotificationService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoints under {@code /api/notifications} for the signed-in user's own
 * notifications: the paged listing, the unread badge count, and the read/delete
 * actions. All work is delegated to {@link NotificationService}.
 */
@RestController
@RequestMapping("/api/notifications")
@RequiredArgsConstructor
public class NotificationController {

    private final NotificationService notificationService;

    /** Lists the signed-in user's notifications, optionally filtered to unread. */
    @GetMapping
    public ResponseEntity<ApiResponse<PagedResponse<NotificationResponse>>> list(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(defaultValue = "all") String filter,
            Authentication authentication
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                notificationService.list(authentication.getName(), page, size, filter)
        ));
    }

    /** Returns the signed-in user's total and unread notification counts. */
    @GetMapping("/count")
    public ResponseEntity<ApiResponse<NotificationCountResponse>> count(Authentication authentication) {
        return ResponseEntity.ok(ApiResponse.ok(notificationService.getCount(authentication.getName())));
    }

    /** Marks a single notification as read. */
    @PatchMapping("/{notificationId}/read")
    public ResponseEntity<ApiResponse<Void>> markRead(
            @PathVariable Long notificationId,
            Authentication authentication
    ) {
        notificationService.markRead(authentication.getName(), notificationId);
        return ResponseEntity.ok(ApiResponse.okMessage("Notification marked as read."));
    }

    /** Marks all of the signed-in user's notifications as read. */
    @PostMapping("/read-all")
    public ResponseEntity<ApiResponse<Void>> markAllRead(Authentication authentication) {
        notificationService.markAllRead(authentication.getName());
        return ResponseEntity.ok(ApiResponse.okMessage("All notifications marked as read."));
    }

    /** Deletes a single notification. */
    @DeleteMapping("/{notificationId}")
    public ResponseEntity<ApiResponse<Void>> delete(
            @PathVariable Long notificationId,
            Authentication authentication
    ) {
        notificationService.delete(authentication.getName(), notificationId);
        return ResponseEntity.ok(ApiResponse.okMessage("Notification removed."));
    }

    /** Clears every notification of the signed-in user. */
    @DeleteMapping
    public ResponseEntity<ApiResponse<Void>> clearAll(Authentication authentication) {
        notificationService.clearAll(authentication.getName());
        return ResponseEntity.ok(ApiResponse.okMessage("All notifications cleared."));
    }
}
