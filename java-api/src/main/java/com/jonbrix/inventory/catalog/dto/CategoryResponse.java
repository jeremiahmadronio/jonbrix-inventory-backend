package com.jonbrix.inventory.catalog.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.List;

/** Category payload including product counts and its specific categories. */
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CategoryResponse {

    private Long categoryId;
    private String categoryName;
    private Long parentCategoryId;
    private long productCount;
    private long totalProductCount;
    private List<SpecificCategoryDto> specificCategories;
}
