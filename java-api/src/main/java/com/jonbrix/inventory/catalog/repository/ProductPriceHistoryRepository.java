package com.jonbrix.inventory.catalog.repository;

import com.jonbrix.inventory.catalog.model.ProductPriceHistory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/**
 * Spring Data repository for {@link ProductPriceHistory}, providing a paginated
 * price-change history per product with the changing user eagerly fetched.
 */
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
    /** Returns a paginated history of price changes for a product. */
    public Page<ProductPriceHistory> findPageByProductId(
            @Param("productId") Long productId,
            Pageable pageable
    );
}
