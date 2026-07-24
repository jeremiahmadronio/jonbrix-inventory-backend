package com.jonbrix.inventory.auth.repository;

import com.jonbrix.inventory.auth.model.Role;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * Data access for {@link Role} definitions.
 *
 * <p>All finders eagerly fetch the role's permissions so the access-control
 * checks never trigger lazy-loading. Live lookups exclude purged roles; the
 * archive and trash listings are the deliberate exceptions.
 */
@Repository
public interface RoleRepository extends JpaRepository<Role, Long> {

    /** Active roles (not archived, deleted, or purged) with their permissions, ordered by id ascending. */
    @Query("""
            SELECT DISTINCT r FROM Role r
            LEFT JOIN FETCH r.permissions
            WHERE r.isActive = true
              AND r.deletedAt IS NULL
              AND r.purgedAt IS NULL
            ORDER BY r.roleId ASC
            """)
    List<Role> findAllActiveWithPermissions();

    /** Archived roles (deactivated but not deleted) with their permissions, ordered by id descending. */
    @Query("""
            SELECT DISTINCT r FROM Role r
            LEFT JOIN FETCH r.permissions
            WHERE r.isActive = false
              AND r.deletedAt IS NULL
              AND r.purgedAt IS NULL
            ORDER BY r.roleId DESC
            """)
    List<Role> findAllArchivedWithPermissions();

    /** Roles moved to the trash (deleted but not purged) with their permissions, most recently deleted first. */
    @Query("""
            SELECT DISTINCT r FROM Role r
            LEFT JOIN FETCH r.permissions
            WHERE r.deletedAt IS NOT NULL
              AND r.purgedAt IS NULL
            ORDER BY r.deletedAt DESC
            """)
    List<Role> findAllDeletedWithPermissions();

    /** A single role with its permissions by id, including archived and deleted rows. */
    @Query("""
            SELECT DISTINCT r FROM Role r
            LEFT JOIN FETCH r.permissions
            WHERE r.roleId = :roleId
            """)
    Optional<Role> findByIdWithPermissions(@Param("roleId") Long roleId);

    /** A single role with its permissions by id, excluding purged rows. */
    @Query("""
            SELECT DISTINCT r FROM Role r
            LEFT JOIN FETCH r.permissions
            WHERE r.roleId = :roleId
              AND r.purgedAt IS NULL
            """)
    Optional<Role> findByIdNotPurgedWithPermissions(@Param("roleId") Long roleId);

    /** Role matching the name case-insensitively and ignoring surrounding whitespace, excluding purged rows. */
    @Query("""
            SELECT DISTINCT r FROM Role r
            LEFT JOIN FETCH r.permissions
            WHERE LOWER(TRIM(r.roleName)) = LOWER(TRIM(:roleName))
              AND r.purgedAt IS NULL
            """)
    Optional<Role> findByRoleNameIgnoreCaseWithPermissions(@Param("roleName") String roleName);
}
