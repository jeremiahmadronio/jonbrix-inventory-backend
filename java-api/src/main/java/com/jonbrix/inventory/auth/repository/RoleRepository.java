package com.jonbrix.inventory.auth.repository;

import com.jonbrix.inventory.auth.model.Role;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface RoleRepository extends JpaRepository<Role, Long> {

    @Query("""
            SELECT DISTINCT r FROM Role r
            LEFT JOIN FETCH r.permissions
            WHERE LOWER(TRIM(r.roleName)) = LOWER(TRIM(:roleName))
            """)
    Optional<Role> findByRoleNameIgnoreCaseWithPermissions(@Param("roleName") String roleName);
}
