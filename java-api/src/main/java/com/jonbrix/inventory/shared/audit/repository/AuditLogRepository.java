package com.jonbrix.inventory.shared.audit.repository;

import com.jonbrix.inventory.shared.audit.model.AuditLog;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

/**
 * Spring Data repository for {@link AuditLog}. Provides paged recent-activity
 * lookups (global and per-user) with user/role eagerly fetched, a single-record
 * detail lookup, and the aggregate counts/facets that back the audit dashboard.
 */
@Repository
public interface AuditLogRepository
        extends JpaRepository<AuditLog, Long>, JpaSpecificationExecutor<AuditLog> {

    @Query("""
            SELECT a FROM AuditLog a
            LEFT JOIN FETCH a.user u
            LEFT JOIN FETCH u.role
            ORDER BY a.createdAt DESC, a.logId DESC
            """)
    List<AuditLog> findRecentWithUser(Pageable pageable);

    @Query("""
            SELECT a FROM AuditLog a
            WHERE a.user.userId = :userId
            ORDER BY a.createdAt DESC, a.logId DESC
            """)
    List<AuditLog> findRecentByUserId(@Param("userId") Long userId, Pageable pageable);

    @Query("""
            SELECT a FROM AuditLog a
            LEFT JOIN FETCH a.user u
            LEFT JOIN FETCH u.role
            WHERE a.logId = :logId
            """)
    Optional<AuditLog> findByIdWithUser(@Param("logId") Long logId);

    @Query("""
            SELECT a FROM AuditLog a
            LEFT JOIN FETCH a.user u
            LEFT JOIN FETCH u.role
            ORDER BY a.createdAt DESC, a.logId DESC
            """)
    List<AuditLog> findAllWithUserOrderByCreatedAtDesc();

    @Query("SELECT COUNT(a) FROM AuditLog a WHERE a.createdAt >= :since")
    long countSince(@Param("since") OffsetDateTime since);

    @Query("SELECT COUNT(DISTINCT a.user.userId) FROM AuditLog a WHERE a.user IS NOT NULL")
    long countDistinctUsers();

    @Query("""
            SELECT COUNT(a) FROM AuditLog a
            WHERE UPPER(a.action) IN ('DELETE', 'VOID', 'ARCHIVE', 'REJECT', 'ADJUST')
            """)
    long countCriticalActions();

    @Query("SELECT DISTINCT a.action FROM AuditLog a WHERE a.action IS NOT NULL ORDER BY a.action ASC")
    List<String> findDistinctActions();

    @Query("SELECT DISTINCT a.entityType FROM AuditLog a WHERE a.entityType IS NOT NULL ORDER BY a.entityType ASC")
    List<String> findDistinctEntityTypes();
}
