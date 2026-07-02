package com.jonbrix.inventory.auth.repository;

import com.jonbrix.inventory.auth.model.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface UserRepository extends JpaRepository<User, Long> {

    @Query("""
            SELECT DISTINCT u FROM User u
            JOIN FETCH u.role r
            WHERE u.isActive = true
              AND u.deletedAt IS NULL
              AND u.purgedAt IS NULL
            ORDER BY u.userId ASC
            """)
    List<User> findAllActiveWithRole();

    @Query("""
            SELECT DISTINCT u FROM User u
            JOIN FETCH u.role r
            WHERE u.isActive = false
              AND u.deletedAt IS NULL
              AND u.purgedAt IS NULL
            ORDER BY u.userId DESC
            """)
    List<User> findAllArchivedWithRole();

    @Query("""
            SELECT DISTINCT u FROM User u
            JOIN FETCH u.role r
            WHERE u.deletedAt IS NOT NULL
              AND u.purgedAt IS NULL
            ORDER BY u.deletedAt DESC
            """)
    List<User> findAllDeletedWithRole();

    @Query("""
            SELECT DISTINCT u FROM User u
            JOIN FETCH u.role r
            WHERE u.userId = :userId
              AND u.purgedAt IS NULL
            """)
    Optional<User> findByIdNotPurgedWithRole(@Param("userId") Long userId);

    @Query("""
            SELECT DISTINCT u FROM User u
            JOIN FETCH u.role r
            WHERE u.userId = :userId
            """)
    Optional<User> findByIdWithRole(@Param("userId") Long userId);

    @Query("""
            SELECT DISTINCT u FROM User u
            WHERE LOWER(TRIM(u.username)) = LOWER(TRIM(:username))
              AND u.deletedAt IS NULL
              AND u.purgedAt IS NULL
            """)
    Optional<User> findLiveByUsernameIgnoreCase(@Param("username") String username);

    @Query("""
            SELECT DISTINCT u FROM User u
            WHERE u.email IS NOT NULL
              AND LOWER(TRIM(u.email)) = LOWER(TRIM(:email))
              AND u.deletedAt IS NULL
              AND u.purgedAt IS NULL
            """)
    Optional<User> findLiveByEmailIgnoreCase(@Param("email") String email);

    @Query("""
            SELECT DISTINCT u FROM User u
            JOIN FETCH u.role r
            LEFT JOIN FETCH r.permissions
            WHERE u.deletedAt IS NULL
              AND u.purgedAt IS NULL
              AND LOWER(TRIM(u.username)) = LOWER(TRIM(:username))
            """)
    Optional<User> findActiveByUsernameIgnoreCase(@Param("username") String username);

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
