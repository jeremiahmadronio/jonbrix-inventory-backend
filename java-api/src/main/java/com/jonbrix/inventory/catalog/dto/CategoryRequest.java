package com.jonbrix.inventory.catalog.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.ArrayList;
import java.util.List;

/** Validated payload for creating or updating a category and its specific categories. */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class CategoryRequest {

    @NotBlank(message = "Category name is required")
    @Size(max = 40, message = "Category name must not exceed 40 characters")
    private String categoryName;

    private Long parentCategoryId;

    @Valid
    @Size(max = 30, message = "A category can have at most 30 specific categories")
    private List<SpecificCategoryDto> specificCategories = new ArrayList<>();
}
