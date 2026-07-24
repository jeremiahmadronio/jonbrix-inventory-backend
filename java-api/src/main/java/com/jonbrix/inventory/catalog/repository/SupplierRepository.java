package com.jonbrix.inventory.catalog.repository;

import com.jonbrix.inventory.catalog.model.Supplier;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * Spring Data repository for {@link Supplier}. Exposes active/non-archived and
 * archived/deleted queries, status filtering and counts, and name uniqueness
 * checks (all excluding soft-deleted/purged rows).
 */
@Repository
public interface SupplierRepository extends JpaRepository<Supplier, Long> {

    @Query("""
            SELECT s FROM Supplier s
            WHERE s.deletedAt IS NULL
              AND s.purgedAt IS NULL
              AND s.status <> 'Archived'
            ORDER BY s.supplierName ASC
            """)
    List<Supplier> findAllActive();

    @Query("""
            SELECT s FROM Supplier s
            WHERE s.deletedAt IS NULL
              AND s.purgedAt IS NULL
              AND s.status = 'Active'
            ORDER BY s.supplierName ASC
            """)
    List<Supplier> findAllActiveOnly();

    @Query("""
            SELECT s FROM Supplier s
            WHERE s.deletedAt IS NULL
              AND s.purgedAt IS NULL
              AND s.status <> 'Archived'
            ORDER BY s.supplierName ASC
            """)
    Page<Supplier> findPageNonArchived(Pageable pageable);

    @Query("""
            SELECT s FROM Supplier s
            WHERE s.deletedAt IS NULL
              AND s.purgedAt IS NULL
              AND s.status <> 'Archived'
              AND LOWER(s.status) = LOWER(:status)
            ORDER BY s.supplierName ASC
            """)
    Page<Supplier> findPageByStatus(
            @Param("status") String status,
            Pageable pageable
    );

    @Query("""
            SELECT s FROM Supplier s
            WHERE s.deletedAt IS NULL
              AND s.purgedAt IS NULL
              AND s.status <> 'Archived'
              AND LOWER(s.status) = LOWER(:status)
            ORDER BY s.supplierName ASC
            """)
    List<Supplier> findListByStatus(@Param("status") String status);

    @Query("""
            SELECT COUNT(s) FROM Supplier s
            WHERE s.deletedAt IS NULL
              AND s.purgedAt IS NULL
              AND s.status <> 'Archived'
            """)
    long countAllNonArchived();

    @Query("""
            SELECT COUNT(s) FROM Supplier s
            WHERE s.deletedAt IS NULL
              AND s.purgedAt IS NULL
              AND LOWER(s.status) = LOWER(:status)
            """)
    long countByStatusNonDeleted(@Param("status") String status);

    @Query("""
            SELECT COUNT(s) > 0 FROM Supplier s
            WHERE s.deletedAt IS NULL
              AND s.purgedAt IS NULL
              AND LOWER(TRIM(s.supplierName)) = LOWER(TRIM(:name))
            """)
    boolean existsActiveByNameIgnoreCase(@Param("name") String name);

    @Query("""
            SELECT COUNT(s) > 0 FROM Supplier s
            WHERE s.deletedAt IS NULL
              AND s.purgedAt IS NULL
              AND s.supplierId <> :supplierId
              AND LOWER(TRIM(s.supplierName)) = LOWER(TRIM(:name))
            """)
    boolean existsActiveByNameIgnoreCaseAndIdNot(
            @Param("name") String name,
            @Param("supplierId") Long supplierId
    );

    @Query("""
            SELECT s FROM Supplier s
            WHERE s.status = 'Archived'
              AND s.deletedAt IS NULL
              AND s.purgedAt IS NULL
            ORDER BY s.createdAt DESC
            """)
    List<Supplier> findAllArchived();

    @Query("""
            SELECT s FROM Supplier s
            WHERE s.status = 'Deleted'
              AND s.purgedAt IS NULL
            ORDER BY s.deletedAt DESC, s.createdAt DESC
            """)
    List<Supplier> findAllDeleted();
}
