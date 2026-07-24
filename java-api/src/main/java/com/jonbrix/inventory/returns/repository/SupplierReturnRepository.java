package com.jonbrix.inventory.returns.repository;

import com.jonbrix.inventory.returns.model.SupplierReturn;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * Spring Data repository for {@link SupplierReturn}. Provides non-archived
 * counts, an active-row lookup with supplier/approver/items eagerly fetched,
 * and archived / deleted listings.
 */
@Repository
public interface SupplierReturnRepository
        extends JpaRepository<SupplierReturn, Long>, JpaSpecificationExecutor<SupplierReturn> {

    @Query("""
            SELECT COUNT(r) FROM SupplierReturn r
            WHERE r.deletedAt IS NULL
              AND r.purgedAt IS NULL
              AND r.status <> 'Archived'
            """)
    long countNonArchived();

    @Query("""
            SELECT DISTINCT r FROM SupplierReturn r
            JOIN FETCH r.supplier
            LEFT JOIN FETCH r.approvedBy
            LEFT JOIN FETCH r.items i
            LEFT JOIN FETCH i.product
            WHERE r.returnId = :returnId
              AND r.deletedAt IS NULL
              AND r.purgedAt IS NULL
            """)
    Optional<SupplierReturn> findActiveByIdWithRelations(@Param("returnId") Long returnId);

    @Query("""
            SELECT DISTINCT r FROM SupplierReturn r
            JOIN FETCH r.supplier
            LEFT JOIN FETCH r.items
            WHERE r.returnId = :returnId
              AND r.purgedAt IS NULL
            """)
    Optional<SupplierReturn> findByIdWithRelationsNotPurged(@Param("returnId") Long returnId);

    @Query("""
            SELECT DISTINCT r FROM SupplierReturn r
            JOIN FETCH r.supplier
            LEFT JOIN FETCH r.items
            WHERE r.status = 'Archived'
              AND r.deletedAt IS NULL
              AND r.purgedAt IS NULL
            ORDER BY r.createdAt DESC
            """)
    List<SupplierReturn> findAllArchivedWithRelations();

    @Query("""
            SELECT DISTINCT r FROM SupplierReturn r
            JOIN FETCH r.supplier
            LEFT JOIN FETCH r.items
            WHERE (r.status = 'Deleted' OR r.deletedAt IS NOT NULL)
              AND r.purgedAt IS NULL
            ORDER BY r.deletedAt DESC, r.createdAt DESC
            """)
    List<SupplierReturn> findAllDeletedWithRelations();
}
