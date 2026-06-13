package com.jonbrix.inventory.returns.repository;

import com.jonbrix.inventory.returns.model.SupplierReturn;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;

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
}
