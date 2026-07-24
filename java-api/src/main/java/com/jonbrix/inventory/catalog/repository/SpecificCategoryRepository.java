package com.jonbrix.inventory.catalog.repository;

import com.jonbrix.inventory.catalog.model.SpecificCategory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * Spring Data repository for {@link SpecificCategory}, exposing lookups sorted
 * by name and scoped to a parent category.
 */
@Repository
public interface SpecificCategoryRepository extends JpaRepository<SpecificCategory, Long> {

    List<SpecificCategory> findAllByOrderByNameAsc();

    List<SpecificCategory> findByCategoryCategoryIdOrderByNameAsc(Long categoryId);
}
