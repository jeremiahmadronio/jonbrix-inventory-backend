package com.jonbrix.inventory.auth.model;

import com.jonbrix.inventory.shared.security.AesStringConverter;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.OffsetDateTime;

@Entity
@Table(name = "users")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "user_id")
    private Long userId;

    @Column(name = "username", nullable = false, length = 100)
    private String username;

    @Convert(converter = AesStringConverter.class)
    @Column(name = "full_name", nullable = false, length = 255)
    private String fullName;

    @Column(name = "employee_code", unique = true, length = 50)
    private String employeeCode;

    @Column(name = "email", length = 255)
    private String email;

    @Convert(converter = AesStringConverter.class)
    @Column(name = "address", columnDefinition = "TEXT")
    private String address;

    @Column(name = "password_hash", nullable = false, length = 255)
    private String passwordHash;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "role_id", nullable = false)
    private Role role;

    @Column(name = "avatar_url", columnDefinition = "TEXT")
    private String avatarUrl;

    @Column(name = "is_active", nullable = false)
    @Builder.Default
    private Boolean isActive = true;

    @Column(name = "is_locked", nullable = false)
    @Builder.Default
    private Boolean isLocked = false;

    @Column(name = "must_change_password", nullable = false)
    @Builder.Default
    private Boolean mustChangePassword = false;

    @Column(name = "failed_attempts", nullable = false)
    @Builder.Default
    private Integer failedAttempts = 0;

    @Column(name = "totp_enabled", nullable = false)
    @Builder.Default
    private Boolean totpEnabled = false;

    @Convert(converter = AesStringConverter.class)
    @Column(name = "totp_secret", length = 255)
    private String totpSecret;

    @Column(name = "current_session_token", length = 255)
    private String currentSessionToken;

    @Column(name = "session_last_active")
    private OffsetDateTime sessionLastActive;

    @Convert(converter = AesStringConverter.class)
    @Column(name = "session_device_info", columnDefinition = "TEXT")
    private String sessionDeviceInfo;

    @Column(name = "last_login_at")
    private OffsetDateTime lastLoginAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "deleted_at")
    private OffsetDateTime deletedAt;

    @Column(name = "purged_at")
    private OffsetDateTime purgedAt;
}
