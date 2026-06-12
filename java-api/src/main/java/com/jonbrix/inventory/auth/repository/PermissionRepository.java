package com.jonbrix.inventory.auth.repository;

import com.jonbrix.inventory.auth.model.Permission;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface PermissionRepository extends JpaRepository<Permission, Long> {

    Optional<Permission> findByModuleNameAndActionName(String moduleName, String actionName);
}
