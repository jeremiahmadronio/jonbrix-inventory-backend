package com.jonbrix.inventory.auth.repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import com.jonbrix.inventory.auth.model.PasswordResetCode;

@Repository
public interface PasswordResetCodeRepository extends JpaRepository<PasswordResetCode, Long> {

    /** Latest code row that has not been consumed and has not yet been verified into a token. */
    Optional<PasswordResetCode> findFirstByUser_UserIdAndUsedAtIsNullAndResetTokenHashIsNullOrderByCreatedAtDesc(
            Long userId
    );

    /** All still-active rows (unused codes or pending reset tokens) for a user. */
    List<PasswordResetCode> findByUser_UserIdAndUsedAtIsNull(Long userId);

    long countByUser_UserIdAndCreatedAtAfter(Long userId, OffsetDateTime since);

    Optional<PasswordResetCode> findFirstByResetTokenHashAndUsedAtIsNullOrderByCreatedAtDesc(String resetTokenHash);
}
