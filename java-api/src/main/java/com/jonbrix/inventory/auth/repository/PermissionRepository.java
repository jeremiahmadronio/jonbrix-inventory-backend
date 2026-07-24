package com.jonbrix.inventory.auth.repository;

import com.jonbrix.inventory.auth.model.Permission;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/**
 * Data access for {@link Permission} rows — the individual module/action grants
 * that make up a role.
 */
@Repository
public interface PermissionRepository extends JpaRepository<Permission, Long> {

    /** Looks up a single grant by its module and action names. */
    Optional<Permission> findByModuleNameAndActionName(String moduleName, String actionName);
}
