package com.jonbrix.inventory.catalog.controller;

import com.jonbrix.inventory.catalog.dto.CategoryRequest;
import com.jonbrix.inventory.catalog.dto.CategoryResponse;
import com.jonbrix.inventory.catalog.service.CategoryService;
import com.jonbrix.inventory.shared.dto.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * REST endpoints for product categories: listing, creation, update, and deletion
 * (with optional reassignment of affected products). Thin controller delegating
 * all business rules to {@link CategoryService}.
 */
@RestController
@RequestMapping("/api/categories")
@RequiredArgsConstructor
public class CategoryController {

    private final CategoryService categoryService;

    /** Lists all categories with their product counts. */
    @GetMapping
    public ResponseEntity<ApiResponse<List<CategoryResponse>>> listCategories() {
        return ResponseEntity.ok(ApiResponse.ok(categoryService.listCategories()));
    }

    /** Creates a new category. */
    @PostMapping
    public ResponseEntity<ApiResponse<CategoryResponse>> createCategory(
            @Valid @RequestBody CategoryRequest request,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        CategoryResponse created = categoryService.createCategory(request, actor);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Category created successfully", created));
    }

    /** Updates an existing category. */
    @PutMapping("/{categoryId}")
    public ResponseEntity<ApiResponse<CategoryResponse>> updateCategory(
            @PathVariable Long categoryId,
            @Valid @RequestBody CategoryRequest request,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        CategoryResponse updated = categoryService.updateCategory(categoryId, request, actor);
        return ResponseEntity.ok(ApiResponse.ok("Category updated successfully", updated));
    }

    /** Deletes a category, optionally reassigning its products to another category. */
    @DeleteMapping("/{categoryId}")
    public ResponseEntity<ApiResponse<Void>> deleteCategory(
            @PathVariable Long categoryId,
            @RequestParam(required = false) Long reassignToCategoryId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        categoryService.deleteCategory(categoryId, reassignToCategoryId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Category deleted successfully"));
    }
}
