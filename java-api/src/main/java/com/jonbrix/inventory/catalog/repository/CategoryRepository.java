package com.jonbrix.inventory.catalog.repository;

import com.jonbrix.inventory.catalog.model.Category;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface CategoryRepository extends JpaRepository<Category, Long> {

    List<Category> findAllByOrderByCategoryNameAsc();

    boolean existsByCategoryNameIgnoreCase(String categoryName);

    boolean existsByCategoryNameIgnoreCaseAndCategoryIdNot(String categoryName, Long categoryId);

    @Modifying
    @Query("UPDATE Category c SET c.parentCategory = null WHERE c.parentCategory.categoryId = :parentId")
    void clearParentReference(@Param("parentId") Long parentId);
}
