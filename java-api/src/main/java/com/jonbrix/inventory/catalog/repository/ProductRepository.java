package com.jonbrix.inventory.catalog.repository;

import com.jonbrix.inventory.catalog.model.Category;
import com.jonbrix.inventory.catalog.model.Product;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface ProductRepository extends JpaRepository<Product, Long> {

    long countByCategoryCategoryId(Long categoryId);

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

    @Modifying
    @Query("UPDATE Product p SET p.category = :targetCategory WHERE p.category.categoryId = :sourceCategoryId")
    int reassignCategory(
            @Param("sourceCategoryId") Long sourceCategoryId,
            @Param("targetCategory") Category targetCategory
    );
}
