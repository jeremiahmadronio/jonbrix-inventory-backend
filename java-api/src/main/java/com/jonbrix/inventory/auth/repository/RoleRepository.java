package com.jonbrix.inventory.auth.repository;

import com.jonbrix.inventory.auth.model.Role;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface RoleRepository extends JpaRepository<Role, Long> {

    @Query("""
            SELECT DISTINCT r FROM Role r
            LEFT JOIN FETCH r.permissions
            WHERE r.isActive = true
              AND r.deletedAt IS NULL
              AND r.purgedAt IS NULL
            ORDER BY r.roleId ASC
            """)
    List<Role> findAllActiveWithPermissions();

    @Query("""
            SELECT DISTINCT r FROM Role r
            LEFT JOIN FETCH r.permissions
            WHERE r.isActive = false
              AND r.deletedAt IS NULL
              AND r.purgedAt IS NULL
            ORDER BY r.roleId DESC
            """)
    List<Role> findAllArchivedWithPermissions();

    @Query("""
            SELECT DISTINCT r FROM Role r
            LEFT JOIN FETCH r.permissions
            WHERE r.deletedAt IS NOT NULL
              AND r.purgedAt IS NULL
            ORDER BY r.deletedAt DESC
            """)
    List<Role> findAllDeletedWithPermissions();

    @Query("""
            SELECT DISTINCT r FROM Role r
            LEFT JOIN FETCH r.permissions
            WHERE r.roleId = :roleId
            """)
    Optional<Role> findByIdWithPermissions(@Param("roleId") Long roleId);

    @Query("""
            SELECT DISTINCT r FROM Role r
            LEFT JOIN FETCH r.permissions
            WHERE r.roleId = :roleId
              AND r.purgedAt IS NULL
            """)
    Optional<Role> findByIdNotPurgedWithPermissions(@Param("roleId") Long roleId);

    @Query("""
            SELECT DISTINCT r FROM Role r
            LEFT JOIN FETCH r.permissions
            WHERE LOWER(TRIM(r.roleName)) = LOWER(TRIM(:roleName))
              AND r.purgedAt IS NULL
            """)
    Optional<Role> findByRoleNameIgnoreCaseWithPermissions(@Param("roleName") String roleName);
}
