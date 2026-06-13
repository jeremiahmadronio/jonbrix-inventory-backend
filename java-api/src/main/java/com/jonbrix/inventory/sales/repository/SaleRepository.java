package com.jonbrix.inventory.sales.repository;

import com.jonbrix.inventory.sales.model.Sale;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface SaleRepository extends JpaRepository<Sale, Long> {

    @Query("""
            SELECT DISTINCT s FROM Sale s
            LEFT JOIN FETCH s.items i
            LEFT JOIN FETCH i.product
            WHERE s.voidedAt IS NULL
              AND s.status <> 'Voided'
            ORDER BY s.createdAt DESC
            """)
    List<Sale> findReturnableSalesWithItems();
}
