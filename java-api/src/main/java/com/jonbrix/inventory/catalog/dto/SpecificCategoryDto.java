package com.jonbrix.inventory.catalog.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** A specific (sub) category belonging to a parent category. */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SpecificCategoryDto {

    private Long specificCategoryId;

    @NotBlank(message = "Specific category name is required")
    @Size(max = 40, message = "Specific category name must not exceed 40 characters")
    private String name;
}
