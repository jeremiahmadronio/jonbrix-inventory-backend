package com.jonbrix.inventory.catalog.repository;

import com.jonbrix.inventory.catalog.model.Category;
import com.jonbrix.inventory.catalog.model.Product;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * Spring Data repository for {@link Product}. Provides SKU uniqueness checks,
 * eager relation fetches for detail views, category/supplier aggregate counts,
 * and bulk category reassignment.
 */
@Repository
public interface ProductRepository extends JpaRepository<Product, Long>, JpaSpecificationExecutor<Product> {

    long countByCategoryCategoryId(Long categoryId);

    boolean existsBySkuIgnoreCaseAndDeletedAtIsNullAndPurgedAtIsNull(String sku);

    boolean existsBySkuIgnoreCaseAndProductIdNotAndDeletedAtIsNullAndPurgedAtIsNull(
            String sku,
            Long productId
    );

    @Query("""
            SELECT p FROM Product p
            JOIN FETCH p.category
            LEFT JOIN FETCH p.specificCategory
            LEFT JOIN FETCH p.supplier
            WHERE p.productId = :productId
              AND p.deletedAt IS NULL
              AND p.purgedAt IS NULL
            """)
    Optional<Product> findActiveByIdWithRelations(@Param("productId") Long productId);

    @Query("""
            SELECT p FROM Product p
            JOIN FETCH p.category
            LEFT JOIN FETCH p.specificCategory
            LEFT JOIN FETCH p.supplier
            WHERE p.productId = :productId
              AND p.purgedAt IS NULL
            """)
    Optional<Product> findByIdWithRelationsNotPurged(@Param("productId") Long productId);

    @Query("""
            SELECT p.category.categoryId, COUNT(p)
            FROM Product p
            WHERE p.deletedAt IS NULL
              AND p.purgedAt IS NULL
              AND p.status <> 'Archived'
            GROUP BY p.category.categoryId
            """)
    List<Object[]> countActiveProductsByCategory();

    @Query("""
            SELECT p.category.categoryId, COUNT(p)
            FROM Product p
            GROUP BY p.category.categoryId
            """)
    List<Object[]> countAllProductsByCategory();

    @Query("""
            SELECT p.supplier.supplierId, COUNT(p)
            FROM Product p
            WHERE p.supplier IS NOT NULL
              AND p.deletedAt IS NULL
              AND p.purgedAt IS NULL
              AND p.status <> 'Archived'
            GROUP BY p.supplier.supplierId
            """)
    List<Object[]> countActiveProductsBySupplier();

    @Query("""
            SELECT p
            FROM Product p
            JOIN FETCH p.category
            LEFT JOIN FETCH p.specificCategory
            WHERE p.supplier.supplierId = :supplierId
              AND p.deletedAt IS NULL
              AND p.purgedAt IS NULL
              AND p.status <> 'Archived'
            ORDER BY LOWER(p.productName) ASC
            """)
    List<Product> findActiveBySupplierId(@Param("supplierId") Long supplierId);

    @Query("""
            SELECT p
            FROM Product p
            JOIN FETCH p.category
            LEFT JOIN FETCH p.supplier
            WHERE p.deletedAt IS NULL
              AND p.purgedAt IS NULL
              AND p.status = 'Active'
            ORDER BY LOWER(p.productName) ASC
            """)
    List<Product> findAllActiveForPos();

    @Modifying
    @Query("""
            UPDATE Product p
            SET p.category = :targetCategory,
                p.specificCategory = null
            WHERE p.category.categoryId = :sourceCategoryId
            """)
    int reassignCategory(
            @Param("sourceCategoryId") Long sourceCategoryId,
            @Param("targetCategory") Category targetCategory
    );

    @Modifying
    @Query("""
            UPDATE Product p
            SET p.specificCategory = null
            WHERE p.specificCategory.specificCategoryId IN :specificCategoryIds
            """)
    void clearSpecificCategories(@Param("specificCategoryIds") List<Long> specificCategoryIds);
}
