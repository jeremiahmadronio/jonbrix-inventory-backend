package com.jonbrix.inventory.catalog.repository;

import com.jonbrix.inventory.catalog.model.ProductPriceHistory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ProductPriceHistoryRepository extends JpaRepository<ProductPriceHistory, Long> {

    @Query("""
            SELECT h FROM ProductPriceHistory h
            LEFT JOIN FETCH h.changedBy
            WHERE h.product.productId = :productId
            ORDER BY h.changedAt DESC
            """)
    List<ProductPriceHistory> findByProductIdWithUser(@Param("productId") Long productId);
}
