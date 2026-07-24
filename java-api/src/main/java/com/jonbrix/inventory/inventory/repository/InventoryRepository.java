package com.jonbrix.inventory.inventory.repository;

import com.jonbrix.inventory.inventory.model.Inventory;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * Spring Data repository for {@link Inventory}. Provides active-row lookups with
 * product relations eagerly fetched, stock-level aggregate counts, and the
 * low/out-of-stock query used by the dashboard and inventory alerts.
 */
@Repository
public interface InventoryRepository extends JpaRepository<Inventory, Long>, JpaSpecificationExecutor<Inventory> {

    Optional<Inventory> findByProductProductId(Long productId);

    List<Inventory> findByProductProductIdIn(List<Long> productIds);

    @Query("""
            SELECT i FROM Inventory i
            JOIN FETCH i.product p
            JOIN FETCH p.category
            LEFT JOIN FETCH p.specificCategory
            LEFT JOIN FETCH p.supplier
            WHERE i.inventoryId = :inventoryId
              AND i.deletedAt IS NULL
              AND i.purgedAt IS NULL
              AND p.deletedAt IS NULL
              AND p.purgedAt IS NULL
              AND p.status <> 'Archived'
            """)
    Optional<Inventory> findActiveByIdWithRelations(@Param("inventoryId") Long inventoryId);

    @Query("""
            SELECT COUNT(i) FROM Inventory i
            JOIN i.product p
            WHERE i.deletedAt IS NULL
              AND i.purgedAt IS NULL
              AND p.deletedAt IS NULL
              AND p.purgedAt IS NULL
              AND p.status <> 'Archived'
              AND p.isService = false
            """)
    long countAllActiveItems();

    @Query("""
            SELECT COUNT(i) FROM Inventory i
            JOIN i.product p
            WHERE i.deletedAt IS NULL
              AND i.purgedAt IS NULL
              AND p.deletedAt IS NULL
              AND p.purgedAt IS NULL
              AND p.status <> 'Archived'
              AND p.isService = false
              AND i.quantity > i.reorderLevel
            """)
    long countNormalStockItems();

    @Query("""
            SELECT COUNT(i) FROM Inventory i
            JOIN i.product p
            WHERE i.deletedAt IS NULL
              AND i.purgedAt IS NULL
              AND p.deletedAt IS NULL
              AND p.purgedAt IS NULL
              AND p.status <> 'Archived'
              AND p.isService = false
              AND i.quantity > 0
              AND i.quantity <= i.reorderLevel
            """)
    long countLowStockItems();

    @Query("""
            SELECT COUNT(i) FROM Inventory i
            JOIN i.product p
            WHERE i.deletedAt IS NULL
              AND i.purgedAt IS NULL
              AND p.deletedAt IS NULL
              AND p.purgedAt IS NULL
              AND p.status <> 'Archived'
              AND p.isService = false
              AND i.quantity <= 0
            """)
    long countOutOfStockItems();

    @Query("""
            SELECT i FROM Inventory i
            JOIN FETCH i.product p
            JOIN FETCH p.category
            LEFT JOIN FETCH p.specificCategory
            LEFT JOIN FETCH p.supplier
            WHERE i.inventoryId = :inventoryId
              AND i.purgedAt IS NULL
            """)
    Optional<Inventory> findByIdWithRelationsNotPurged(@Param("inventoryId") Long inventoryId);

    @Query("""
            SELECT i FROM Inventory i
            JOIN FETCH i.product p
            JOIN FETCH p.category
            WHERE i.deletedAt IS NULL
              AND i.purgedAt IS NULL
              AND p.deletedAt IS NULL
              AND p.purgedAt IS NULL
              AND p.status <> 'Archived'
              AND p.isService = false
              AND i.quantity <= i.reorderLevel
            ORDER BY i.quantity ASC, i.updatedAt DESC
            """)
    List<Inventory> findLowOrOutOfStockItems(Pageable pageable);
}
