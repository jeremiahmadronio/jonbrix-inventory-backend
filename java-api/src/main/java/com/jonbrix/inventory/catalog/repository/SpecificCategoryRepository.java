package com.jonbrix.inventory.catalog.repository;

import com.jonbrix.inventory.catalog.model.SpecificCategory;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SpecificCategoryRepository extends JpaRepository<SpecificCategory, Long> {

    List<SpecificCategory> findAllByOrderByNameAsc();

    List<SpecificCategory> findByCategoryCategoryIdOrderByNameAsc(Long categoryId);
}
