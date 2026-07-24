package com.jonbrix.inventory.auth.repository;

import com.jonbrix.inventory.auth.model.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * Data access for {@link User} accounts.
 *
 * <p>Every finder returns only "live" rows — those with no {@code deletedAt} and
 * no {@code purgedAt} — except the archive and trash listings, which exist to
 * surface those very rows. Lookups by username and email are case-insensitive
 * and ignore surrounding whitespace.
 */
@Repository
public interface UserRepository extends JpaRepository<User, Long> {

    /** Active users (not archived, deleted, or purged) with their role, ordered by id ascending. */
    @Query("""
            SELECT DISTINCT u FROM User u
            JOIN FETCH u.role r
            WHERE u.isActive = true
              AND u.deletedAt IS NULL
              AND u.purgedAt IS NULL
            ORDER BY u.userId ASC
            """)
    List<User> findAllActiveWithRole();

    /** Archived users (deactivated but not deleted) with their role, ordered by id descending. */
    @Query("""
            SELECT DISTINCT u FROM User u
            JOIN FETCH u.role r
            WHERE u.isActive = false
              AND u.deletedAt IS NULL
              AND u.purgedAt IS NULL
            ORDER BY u.userId DESC
            """)
    List<User> findAllArchivedWithRole();

    /** Users moved to the trash (deleted but not purged) with their role, most recently deleted first. */
    @Query("""
            SELECT DISTINCT u FROM User u
            JOIN FETCH u.role r
            WHERE u.deletedAt IS NOT NULL
              AND u.purgedAt IS NULL
            ORDER BY u.deletedAt DESC
            """)
    List<User> findAllDeletedWithRole();

    /** A single user (with role) by id, excluding purged rows. */
    @Query("""
            SELECT DISTINCT u FROM User u
            JOIN FETCH u.role r
            WHERE u.userId = :userId
              AND u.purgedAt IS NULL
            """)
    Optional<User> findByIdNotPurgedWithRole(@Param("userId") Long userId);

    /** A single user (with role) by id, including archived and deleted rows. */
    @Query("""
            SELECT DISTINCT u FROM User u
            JOIN FETCH u.role r
            WHERE u.userId = :userId
            """)
    Optional<User> findByIdWithRole(@Param("userId") Long userId);

    /** Live user matching the username case-insensitively and ignoring surrounding whitespace. */
    @Query("""
            SELECT DISTINCT u FROM User u
            WHERE LOWER(TRIM(u.username)) = LOWER(TRIM(:username))
              AND u.deletedAt IS NULL
              AND u.purgedAt IS NULL
            """)
    Optional<User> findLiveByUsernameIgnoreCase(@Param("username") String username);

    /** Live user matching the email case-insensitively and ignoring surrounding whitespace. */
    @Query("""
            SELECT DISTINCT u FROM User u
            WHERE u.email IS NOT NULL
              AND LOWER(TRIM(u.email)) = LOWER(TRIM(:email))
              AND u.deletedAt IS NULL
              AND u.purgedAt IS NULL
            """)
    Optional<User> findLiveByEmailIgnoreCase(@Param("email") String email);

    /** Live user by username with role and permissions eagerly loaded — used during authentication. */
    @Query("""
            SELECT DISTINCT u FROM User u
            JOIN FETCH u.role r
            LEFT JOIN FETCH r.permissions
            WHERE u.deletedAt IS NULL
              AND u.purgedAt IS NULL
              AND LOWER(TRIM(u.username)) = LOWER(TRIM(:username))
            """)
    Optional<User> findActiveByUsernameIgnoreCase(@Param("username") String username);

    /** Live user by employee code with role and permissions eagerly loaded, matched case-insensitively. */
    @Query("""
            SELECT DISTINCT u FROM User u
            JOIN FETCH u.role r
            LEFT JOIN FETCH r.permissions
            WHERE u.deletedAt IS NULL
              AND u.purgedAt IS NULL
              AND u.employeeCode IS NOT NULL
              AND LOWER(TRIM(u.employeeCode)) = LOWER(TRIM(:employeeCode))
            """)
    Optional<User> findActiveByEmployeeCodeIgnoreCase(@Param("employeeCode") String employeeCode);
}
