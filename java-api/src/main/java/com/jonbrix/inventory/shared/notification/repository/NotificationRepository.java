package com.jonbrix.inventory.shared.notification.repository;

import com.jonbrix.inventory.shared.notification.model.Notification;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/**
 * Data access for {@link Notification}. Every query is scoped to a single
 * recipient so a user can only ever read or change their own notifications.
 */
@Repository
public interface NotificationRepository extends JpaRepository<Notification, Long> {

    /** All of a user's notifications, newest first. */
    Page<Notification> findByUser_UserIdOrderByCreatedAtDesc(Long userId, Pageable pageable);

    /** Only a user's unread notifications, newest first. */
    Page<Notification> findByUser_UserIdAndIsReadFalseOrderByCreatedAtDesc(Long userId, Pageable pageable);

    /** A single notification belonging to the given user, if it exists. */
    Optional<Notification> findByNotificationIdAndUser_UserId(Long notificationId, Long userId);

    long countByUser_UserId(Long userId);

    long countByUser_UserIdAndIsReadFalse(Long userId);

    /** Marks every unread notification of a user as read in one statement. */
    @Modifying
    @Query("UPDATE Notification n SET n.isRead = true WHERE n.user.userId = :userId AND n.isRead = false")
    int markAllReadByUser(@Param("userId") Long userId);

    /** Deletes every notification of a user in one statement. */
    @Modifying
    @Query("DELETE FROM Notification n WHERE n.user.userId = :userId")
    int deleteAllByUser(@Param("userId") Long userId);
}
