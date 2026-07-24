package com.jonbrix.inventory.returns.repository;

import com.jonbrix.inventory.returns.model.CustomerReturn;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * Spring Data repository for {@link CustomerReturn}. Provides non-archived and
 * status counts, an active-row lookup with sale/items eagerly fetched, archived
 * and deleted listings, plus helpers for generating the next RMA number.
 */
@Repository
public interface CustomerReturnRepository
        extends JpaRepository<CustomerReturn, Long>, JpaSpecificationExecutor<CustomerReturn> {

    @Query("""
            SELECT COUNT(r) FROM CustomerReturn r
            WHERE r.deletedAt IS NULL
              AND r.purgedAt IS NULL
              AND r.status <> 'Archived'
            """)
    long countNonArchived();

    @Query("""
            SELECT DISTINCT r FROM CustomerReturn r
            JOIN FETCH r.sale
            LEFT JOIN FETCH r.items i
            LEFT JOIN FETCH i.product
            WHERE r.returnId = :returnId
              AND r.deletedAt IS NULL
              AND r.purgedAt IS NULL
            """)
    Optional<CustomerReturn> findActiveByIdWithRelations(@Param("returnId") Long returnId);

    @Query("""
            SELECT DISTINCT r FROM CustomerReturn r
            JOIN FETCH r.sale
            LEFT JOIN FETCH r.items
            WHERE r.returnId = :returnId
              AND r.purgedAt IS NULL
            """)
    Optional<CustomerReturn> findByIdWithRelationsNotPurged(@Param("returnId") Long returnId);

    @Query("""
            SELECT DISTINCT r FROM CustomerReturn r
            JOIN FETCH r.sale
            LEFT JOIN FETCH r.items
            WHERE r.status = 'Archived'
              AND r.deletedAt IS NULL
              AND r.purgedAt IS NULL
            ORDER BY r.createdAt DESC
            """)
    List<CustomerReturn> findAllArchivedWithRelations();

    @Query("""
            SELECT DISTINCT r FROM CustomerReturn r
            JOIN FETCH r.sale
            LEFT JOIN FETCH r.items
            WHERE (r.status = 'Deleted' OR r.deletedAt IS NOT NULL)
              AND r.purgedAt IS NULL
            ORDER BY r.deletedAt DESC, r.createdAt DESC
            """)
    List<CustomerReturn> findAllDeletedWithRelations();

    @Query("SELECT COALESCE(MAX(r.returnId), 0) FROM CustomerReturn r")
    long findMaxReturnId();

    boolean existsByRmaNumber(String rmaNumber);
}
