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
