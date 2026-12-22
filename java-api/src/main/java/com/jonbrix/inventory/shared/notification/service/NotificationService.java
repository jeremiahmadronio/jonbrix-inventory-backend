package com.jonbrix.inventory.shared.notification.service;

import com.jonbrix.inventory.auth.model.User;
import com.jonbrix.inventory.auth.repository.UserRepository;
import com.jonbrix.inventory.auth.service.RootAdminResolver;
import com.jonbrix.inventory.shared.dto.PagedResponse;
import com.jonbrix.inventory.shared.exception.ResourceNotFoundException;
import com.jonbrix.inventory.shared.notification.dto.NotificationCountResponse;
import com.jonbrix.inventory.shared.notification.dto.NotificationResponse;
import com.jonbrix.inventory.shared.notification.model.Notification;
import com.jonbrix.inventory.shared.notification.model.NotificationType;
import com.jonbrix.inventory.shared.notification.repository.NotificationRepository;
import com.jonbrix.inventory.shared.settings.service.SystemSettingsService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Single place that writes and reads notifications, mirroring how
 * {@code AuditRecorder} centralises audit writes. Business events call the
 * {@code notify*} helpers, which fan a notification out to every administrator
 * account (root admin plus the reserved Administrator role); the read helpers
 * always scope to the signed-in user.
 */
@Service
@RequiredArgsConstructor
public class NotificationService {

    private static final Locale PH_LOCALE = Locale.forLanguageTag("en-PH");

    private final NotificationRepository notificationRepository;
    private final UserRepository userRepository;
    private final RootAdminResolver rootAdminResolver;
    private final SystemSettingsService systemSettingsService;

    // ------------------------------------------------------------------
    // Emit
    // ------------------------------------------------------------------

    /** Fan a notification out to every active administrator account. */
    @Transactional
    public void notifyAdmins(String type, String title, String message, String link) {
        List<User> recipients = userRepository.findAllActiveWithRole().stream()
                .filter(rootAdminResolver::isAdminAccount)
                .toList();
        if (recipients.isEmpty()) {
            return;
        }
        List<Notification> batch = new ArrayList<>();
        for (User recipient : recipients) {
            batch.add(Notification.builder()
                    .user(recipient)
                    .type(type)
                    .title(title)
                    .message(message)
                    .link(link)
                    .isRead(false)
                    .build());
        }
        notificationRepository.saveAll(batch);
    }

    /** Announces that a purchase order was marked as Received. */
    @Transactional
    public void notifyPurchaseOrderReceived(String orderCode, String supplierName, int itemCount) {
        if (!systemSettingsService.isNotifyOrdersEnabled()) {
            return;
        }
        notifyAdmins(
                NotificationType.PURCHASE_ORDER,
                "Purchase Order Received",
                String.format("%s from %s (%d %s) has been marked as Received.",
                        orderCode,
                        supplierName,
                        itemCount,
                        itemCount == 1 ? "item" : "items"),
                "/orders");
    }

    /** Announces a newly created user account. */
    @Transactional
    public void notifyNewUserCreated(String username, String roleName) {
        notifyAdmins(
                NotificationType.NEW_USER,
                "New User Account Created",
                String.format("User account \"%s\" (%s) was created and sent a temporary password.",
                        username, roleName),
                "/users");
    }

    /** Announces a manual stock adjustment (restock, deduct or physical recount). */
    @Transactional
    public void notifyStockAdjustment(String message) {
        notifyAdmins(NotificationType.STOCK_ADJUSTMENT, "Stock Adjustment Recorded", message, "/inventory");
    }

    /**
     * Raises a low-stock alert only when physical stock crosses from above to at
     * (or below) the reorder level, so repeated sales don't spam the same alert.
     */
    @Transactional
    public void notifyLowStockIfCrossed(String productName, int before, int after, int reorderLevel) {
        if (!systemSettingsService.isNotifyLowStockEnabled()) {
            return;
        }
        if (before > reorderLevel && after <= reorderLevel) {
            notifyAdmins(
                    NotificationType.LOW_STOCK,
                    "Low Stock Alert",
                    String.format("%s has dropped to %d units (below reorder level of %d).",
                            productName, after, reorderLevel),
                    "/inventory");
        }
    }

    /** Announces the end-of-day sales summary. */
    @Transactional
    public void notifyDailySalesSummary(BigDecimal revenue, long transactionCount) {
        String amount = NumberFormat.getCurrencyInstance(PH_LOCALE).format(revenue);
        notifyAdmins(
                NotificationType.DAILY_SALES,
                "Daily Sales Summary Ready",
                String.format("Today's store sales reached %s across %d completed %s.",
                        amount, transactionCount, transactionCount == 1 ? "transaction" : "transactions"),
                "/reports");
    }

    // ------------------------------------------------------------------
    // Read
    // ------------------------------------------------------------------

    /** Lists the signed-in user's notifications, optionally limited to unread. */
    @Transactional(readOnly = true)
    public PagedResponse<NotificationResponse> list(String username, int page, int size, String filter) {
        User user = requireUser(username);
        int safePage = Math.max(1, page);
        int safeSize = Math.max(1, size);
        Pageable pageable = PageRequest.of(safePage - 1, safeSize);

        Page<Notification> result = "unread".equalsIgnoreCase(filter)
                ? notificationRepository.findByUser_UserIdAndIsReadFalseOrderByCreatedAtDesc(user.getUserId(), pageable)
                : notificationRepository.findByUser_UserIdOrderByCreatedAtDesc(user.getUserId(), pageable);

        List<NotificationResponse> items = result.getContent().stream()
                .map(this::toResponse)
                .toList();

        return PagedResponse.<NotificationResponse>builder()
                .items(items)
                .page(safePage)
                .size(safeSize)
                .totalItems(result.getTotalElements())
                .totalPages(result.getTotalPages())
                .build();
    }

    /** Returns the signed-in user's total and unread counts. */
    @Transactional(readOnly = true)
    public NotificationCountResponse getCount(String username) {
        User user = requireUser(username);
        return NotificationCountResponse.builder()
                .totalCount(notificationRepository.countByUser_UserId(user.getUserId()))
                .unreadCount(notificationRepository.countByUser_UserIdAndIsReadFalse(user.getUserId()))
                .build();
    }

    /** Marks a single notification (owned by the user) as read. */
    @Transactional
    public void markRead(String username, Long notificationId) {
        User user = requireUser(username);
        Notification notification = notificationRepository
                .findByNotificationIdAndUser_UserId(notificationId, user.getUserId())
                .orElseThrow(() -> new ResourceNotFoundException("Notification not found."));
        if (!Boolean.TRUE.equals(notification.getIsRead())) {
            notification.setIsRead(true);
            notificationRepository.save(notification);
        }
    }

    /** Marks all of the user's unread notifications as read. */
    @Transactional
    public void markAllRead(String username) {
        User user = requireUser(username);
        notificationRepository.markAllReadByUser(user.getUserId());
    }

    /** Deletes a single notification owned by the user. */
    @Transactional
    public void delete(String username, Long notificationId) {
        User user = requireUser(username);
        Notification notification = notificationRepository
                .findByNotificationIdAndUser_UserId(notificationId, user.getUserId())
                .orElseThrow(() -> new ResourceNotFoundException("Notification not found."));
        notificationRepository.delete(notification);
    }

    /** Clears every notification belonging to the user. */
    @Transactional
    public void clearAll(String username) {
        User user = requireUser(username);
        notificationRepository.deleteAllByUser(user.getUserId());
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private User requireUser(String username) {
        return userRepository.findActiveByUsernameIgnoreCase(username)
                .orElseThrow(() -> new ResourceNotFoundException("Authenticated user not found."));
    }

    private NotificationResponse toResponse(Notification notification) {
        return NotificationResponse.builder()
                .id(notification.getNotificationId())
                .type(notification.getType())
                .title(notification.getTitle())
                .message(notification.getMessage())
                .link(notification.getLink())
                .isRead(Boolean.TRUE.equals(notification.getIsRead()))
                .createdAt(notification.getCreatedAt())
                .build();
    }
}
