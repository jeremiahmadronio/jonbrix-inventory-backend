package com.jonbrix.inventory.purchasing.repository;

import com.jonbrix.inventory.purchasing.model.PurchaseOrder;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface PurchaseOrderRepository
        extends JpaRepository<PurchaseOrder, Long>, JpaSpecificationExecutor<PurchaseOrder> {

    @Query("""
            SELECT COUNT(o) FROM PurchaseOrder o
            WHERE o.deletedAt IS NULL
              AND o.purgedAt IS NULL
              AND o.status <> 'Archived'
            """)
    long countNonArchived();

    @Query("""
            SELECT COUNT(o) FROM PurchaseOrder o
            WHERE o.deletedAt IS NULL
              AND o.purgedAt IS NULL
              AND LOWER(o.status) = LOWER(:status)
            """)
    long countByStatusNonDeleted(@Param("status") String status);
}
