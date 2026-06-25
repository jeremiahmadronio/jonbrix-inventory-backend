package com.jonbrix.inventory.catalog.repository;

import com.jonbrix.inventory.catalog.model.SpecificCategory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface SpecificCategoryRepository extends JpaRepository<SpecificCategory, Long> {

    List<SpecificCategory> findAllByOrderByNameAsc();

    List<SpecificCategory> findByCategoryCategoryIdOrderByNameAsc(Long categoryId);
}
    