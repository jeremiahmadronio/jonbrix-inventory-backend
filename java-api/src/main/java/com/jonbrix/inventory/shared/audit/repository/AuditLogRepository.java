package com.jonbrix.inventory.shared.audit.repository;

import com.jonbrix.inventory.shared.audit.model.AuditLog;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AuditLogRepository extends JpaRepository<AuditLog, Long> {
}
