package com.jonbrix.inventory.shared.audit.service;

import com.jonbrix.inventory.auth.model.User;
import com.jonbrix.inventory.auth.repository.UserRepository;
import com.jonbrix.inventory.shared.audit.model.AuditLog;
import com.jonbrix.inventory.shared.audit.repository.AuditLogRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Single place that writes audit-log entries so every module records activity the
 * same way, instead of each service rebuilding {@link AuditLog} on its own.
 */
@Service
@RequiredArgsConstructor
public class AuditRecorder {

    private final AuditLogRepository auditLogRepository;
    private final UserRepository userRepository;

    public void record(User actor, String action, String entityType, Long entityId, String details) {
        auditLogRepository.save(
                AuditLog.builder()
                        .user(actor)
                        .action(action)
                        .entityType(entityType)
                        .entityId(entityId)
                        .details(details)
                        .build()
        );
    }

    /** Records an action an already-loaded user performed on their own account. */
    public void recordUserAction(User actor, String action, String details) {
        record(actor, action, "user", actor != null ? actor.getUserId() : null, details);
    }

    /** Resolves the actor by username first; an unknown actor is logged as "System". */
    public void recordByActor(String actorUsername, String action, String entityType, Long entityId, String details) {
        User actor = (actorUsername == null || actorUsername.isBlank())
                ? null
                : userRepository.findActiveByUsernameIgnoreCase(actorUsername).orElse(null);
        record(actor, action, entityType, entityId, details);
    }
}
