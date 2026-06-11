package com.jonbrix.inventory.auth.repository;

import com.jonbrix.inventory.auth.model.Permission;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface PermissionRepository extends JpaRepository<Permission, Long> {

    Optional<Permission> findByModuleNameAndActionName(String moduleName, String actionName);
}
