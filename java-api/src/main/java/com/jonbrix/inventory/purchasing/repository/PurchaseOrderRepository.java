package com.jonbrix.inventory.purchasing.repository;

import com.jonbrix.inventory.purchasing.model.PurchaseOrder;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/**
 * Spring Data repository for {@link PurchaseOrder}. Provides non-archived counts,
 * status counts, an active-row lookup with supplier/user/items eagerly fetched,
 * and helpers for generating the next unique order code.
 */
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

    @Query("""
            SELECT DISTINCT o FROM PurchaseOrder o
            JOIN FETCH o.supplier
            LEFT JOIN FETCH o.createdBy
            LEFT JOIN FETCH o.voidedBy
            LEFT JOIN FETCH o.items i
            LEFT JOIN FETCH i.product
            WHERE o.orderId = :orderId
              AND o.deletedAt IS NULL
              AND o.purgedAt IS NULL
            """)
    Optional<PurchaseOrder> findActiveByIdWithRelations(@Param("orderId") Long orderId);

    @Query("""
            SELECT DISTINCT o FROM PurchaseOrder o
            JOIN FETCH o.supplier
            LEFT JOIN FETCH o.items
            WHERE o.orderId = :orderId
              AND o.purgedAt IS NULL
            """)
    Optional<PurchaseOrder> findByIdWithRelationsNotPurged(@Param("orderId") Long orderId);

    @Query("SELECT COALESCE(MAX(o.orderId), 0) FROM PurchaseOrder o")
    long findMaxOrderId();

    boolean existsByOrderCode(String orderCode);
}
