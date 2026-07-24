package com.jonbrix.inventory.sales.repository;

import com.jonbrix.inventory.sales.model.Sale;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * Spring Data repository for {@link Sale}. Provides returnable/non-voided
 * listings with items eagerly fetched, a full detail lookup, and a status count.
 */
@Repository
public interface SaleRepository extends JpaRepository<Sale, Long>, JpaSpecificationExecutor<Sale> {

    @Query("""
            SELECT DISTINCT s FROM Sale s
            LEFT JOIN FETCH s.items i
            LEFT JOIN FETCH i.product
            WHERE s.voidedAt IS NULL
              AND s.status <> 'Voided'
            ORDER BY s.createdAt DESC
            """)
    List<Sale> findReturnableSalesWithItems();

    @Query("""
            SELECT DISTINCT s FROM Sale s
            LEFT JOIN FETCH s.items i
            LEFT JOIN FETCH i.product
            LEFT JOIN FETCH i.mechanic
            WHERE s.voidedAt IS NULL
              AND s.status <> 'Voided'
            """)
    List<Sale> findAllNonVoidedWithItems();

    @Query("""
            SELECT DISTINCT s FROM Sale s
            LEFT JOIN FETCH s.items i
            LEFT JOIN FETCH i.product
            LEFT JOIN FETCH i.mechanic
            LEFT JOIN FETCH s.user
            LEFT JOIN FETCH s.customer
            LEFT JOIN FETCH s.posTerminal
            WHERE s.invoiceId = :invoiceId
            """)
    Optional<Sale> findByIdWithDetails(@Param("invoiceId") Long invoiceId);

    @Query("SELECT COUNT(s) FROM Sale s WHERE s.status = :status")
    long countByStatus(@Param("status") String status);
}
