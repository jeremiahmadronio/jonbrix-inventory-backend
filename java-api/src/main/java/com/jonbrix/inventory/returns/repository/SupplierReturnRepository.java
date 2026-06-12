package com.jonbrix.inventory.returns.repository;

import com.jonbrix.inventory.returns.model.SupplierReturn;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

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
}
