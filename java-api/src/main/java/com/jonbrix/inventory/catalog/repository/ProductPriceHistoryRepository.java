package com.jonbrix.inventory.catalog.repository;

import com.jonbrix.inventory.catalog.model.ProductPriceHistory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface ProductPriceHistoryRepository extends JpaRepository<ProductPriceHistory, Long> {

    @Query(
            value = """
                    SELECT h FROM ProductPriceHistory h
                    LEFT JOIN FETCH h.changedBy
                    WHERE h.product.productId = :productId
                    ORDER BY h.changedAt DESC, h.historyId DESC
                    """,
            countQuery = """
                    SELECT COUNT(h) FROM ProductPriceHistory h
                    WHERE h.product.productId = :productId
                    """
    )
    Page<ProductPriceHistory> findPageByProductId(
            @Param("productId") Long productId,
            Pageable pageable
    );
}
