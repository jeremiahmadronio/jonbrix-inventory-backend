package com.jonbrix.inventory.inventory.repository;

import com.jonbrix.inventory.inventory.model.InventoryStockEvent;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/**
 * Spring Data repository for {@link InventoryStockEvent}, providing a paginated
 * stock-change history per inventory row with the acting user eagerly fetched.
 */
@Repository
public interface InventoryStockEventRepository extends JpaRepository<InventoryStockEvent, Long> {

    @Query(
            value = """
                    SELECT e FROM InventoryStockEvent e
                    LEFT JOIN FETCH e.createdBy
                    WHERE e.inventory.inventoryId = :inventoryId
                    ORDER BY e.createdAt DESC, e.eventId DESC
                    """,
            countQuery = """
                    SELECT COUNT(e) FROM InventoryStockEvent e
                    WHERE e.inventory.inventoryId = :inventoryId
                    """
    )
    Page<InventoryStockEvent> findPageByInventoryId(
            @Param("inventoryId") Long inventoryId,
            Pageable pageable
    );

    boolean existsByReferenceTypeAndReferenceId(String referenceType, String referenceId);
}
