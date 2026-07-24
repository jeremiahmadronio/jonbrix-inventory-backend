package com.jonbrix.inventory.catalog.service;

import com.jonbrix.inventory.catalog.dto.CategoryRequest;
import com.jonbrix.inventory.catalog.dto.CategoryResponse;
import com.jonbrix.inventory.catalog.dto.SpecificCategoryDto;
import com.jonbrix.inventory.catalog.model.Category;
import com.jonbrix.inventory.catalog.model.SpecificCategory;
import com.jonbrix.inventory.catalog.repository.CategoryRepository;
import com.jonbrix.inventory.catalog.repository.ProductRepository;
import com.jonbrix.inventory.catalog.repository.SpecificCategoryRepository;
import com.jonbrix.inventory.shared.audit.service.AuditRecorder;
import com.jonbrix.inventory.shared.exception.BadRequestException;
import com.jonbrix.inventory.shared.exception.DuplicateResourceException;
import com.jonbrix.inventory.shared.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Category management: listing categories with their product counts, create/update
 * with nested specific-category sync, and deletion with optional product reassignment.
 * Audit-log writing is delegated to the shared {@link AuditRecorder}.
 */
@Service
@RequiredArgsConstructor
public class CategoryService {

    private final CategoryRepository categoryRepository;
    private final SpecificCategoryRepository specificCategoryRepository;
    private final ProductRepository productRepository;
    private final AuditRecorder auditRecorder;

    /** Lists all categories (excluding the special "Services" category) with their specific categories and product counts. */
    @Transactional(readOnly = true)
    public List<CategoryResponse> listCategories() {
        Map<Long, Long> activeCounts = toCountMap(productRepository.countActiveProductsByCategory());
        Map<Long, Long> totalCounts = toCountMap(productRepository.countAllProductsByCategory());

        Map<Long, List<SpecificCategoryDto>> specificByCategory = new HashMap<>();
        for (SpecificCategory sc : specificCategoryRepository.findAllByOrderByNameAsc()) {
            Long catId = sc.getCategory().getCategoryId();
            specificByCategory
                    .computeIfAbsent(catId, k -> new ArrayList<>())
                    .add(toSpecificDto(sc));
        }

        return categoryRepository.findAllByOrderByCategoryNameAsc().stream()
                .filter(c -> !"Services".equalsIgnoreCase(c.getCategoryName()))
                .map(c -> toResponse(
                        c,
                        activeCounts.getOrDefault(c.getCategoryId(), 0L),
                        totalCounts.getOrDefault(c.getCategoryId(), 0L),
                        specificByCategory.getOrDefault(c.getCategoryId(), List.of())
                ))
                .toList();
    }

    /**
     * Creates a category with its specific categories.
     *
     * @return the created category
     */
    @Transactional
    public CategoryResponse createCategory(CategoryRequest request, String actorUsername) {
        String name = request.getCategoryName().trim();
        if (categoryRepository.existsByCategoryNameIgnoreCase(name)) {
            throw new DuplicateResourceException("Category '" + name + "' already exists.");
        }

        Category parent = resolveParent(request.getParentCategoryId(), null);
        Category category = Category.builder()
                .categoryName(name)
                .parentCategory(parent)
                .build();

        Category saved = categoryRepository.save(category);
        List<SpecificCategoryDto> savedChildren = syncSpecificCategories(saved, request.getSpecificCategories());

        auditRecorder.recordByActor(actorUsername, "CREATE_CATEGORY", "category", saved.getCategoryId(),
                "Created category: " + saved.getCategoryName());
        return toResponse(saved, 0L, 0L, savedChildren);
    }

    /**
     * Updates a category's name, parent, and specific categories.
     *
     * @return the updated category
     */
    @Transactional
    public CategoryResponse updateCategory(Long categoryId, CategoryRequest request, String actorUsername) {
        Category category = categoryRepository.findById(categoryId)
                .orElseThrow(() -> new ResourceNotFoundException("Category not found."));

        String name = request.getCategoryName().trim();
        if (categoryRepository.existsByCategoryNameIgnoreCaseAndCategoryIdNot(name, categoryId)) {
            throw new DuplicateResourceException("Category '" + name + "' already exists.");
        }

        Category parent = resolveParent(request.getParentCategoryId(), categoryId);
        category.setCategoryName(name);
        category.setParentCategory(parent);

        Category updated = categoryRepository.save(category);
        List<SpecificCategoryDto> syncedChildren = syncSpecificCategories(updated, request.getSpecificCategories());

        long activeCount = toCountMap(productRepository.countActiveProductsByCategory())
                .getOrDefault(categoryId, 0L);
        long totalCount = productRepository.countByCategoryCategoryId(categoryId);

        auditRecorder.recordByActor(actorUsername, "UPDATE_CATEGORY", "category", categoryId,
                "Updated category: " + updated.getCategoryName());
        return toResponse(updated, activeCount, totalCount, syncedChildren);
    }

    /**
     * Deletes a category, optionally reassigning its products to another category first.
     *
     * @param reassignToCategoryId target category for the products currently assigned here
     */
    @Transactional
    public void deleteCategory(Long categoryId, Long reassignToCategoryId, String actorUsername) {
        Category category = categoryRepository.findById(categoryId)
                .orElseThrow(() -> new ResourceNotFoundException("Category not found."));

        long referencingProducts = productRepository.countByCategoryCategoryId(categoryId);
        if (referencingProducts > 0) {
            if (reassignToCategoryId == null) {
                throw new BadRequestException(
                        "Cannot delete category while " + referencingProducts
                                + " product(s) are assigned to it. Select a replacement category first."
                );
            }
            if (reassignToCategoryId.equals(categoryId)) {
                throw new BadRequestException("Replacement category must be different from the deleted category.");
            }

            Category target = categoryRepository.findById(reassignToCategoryId)
                    .orElseThrow(() -> new ResourceNotFoundException("Replacement category not found."));

            int movedCount = productRepository.reassignCategory(categoryId, target);
            auditRecorder.recordByActor(actorUsername, "REASSIGN_CATEGORY_PRODUCTS", "category", categoryId,
                    "Moved " + movedCount + " product(s) from '" + category.getCategoryName()
                            + "' to '" + target.getCategoryName() + "'");
        }

        categoryRepository.clearParentReference(categoryId);
        categoryRepository.delete(category);
        auditRecorder.recordByActor(actorUsername, "DELETE_CATEGORY", "category", categoryId,
                "Deleted category: " + category.getCategoryName());
    }

    private List<SpecificCategoryDto> syncSpecificCategories(
            Category category,
            List<SpecificCategoryDto> requested
    ) {
        List<SpecificCategory> existingList =
                specificCategoryRepository.findByCategoryCategoryIdOrderByNameAsc(category.getCategoryId());
        Map<Long, SpecificCategory> existingById = new LinkedHashMap<>();
        for (SpecificCategory sc : existingList) {
            existingById.put(sc.getSpecificCategoryId(), sc);
        }

        List<SpecificCategoryDto> normalized = new ArrayList<>();
        Set<String> seenNames = new HashSet<>();
        if (requested != null) {
            for (SpecificCategoryDto item : requested) {
                if (item == null || item.getName() == null) continue;
                String trimmed = item.getName().trim();
                if (trimmed.isEmpty()) continue;
                if (!seenNames.add(trimmed.toLowerCase())) {
                    throw new BadRequestException("Duplicate specific category '" + trimmed + "' in this category.");
                }
                normalized.add(SpecificCategoryDto.builder()
                        .specificCategoryId(item.getSpecificCategoryId())
                        .name(trimmed)
                        .build());
            }
        }

        Set<Long> retainedIds = new HashSet<>();
        for (SpecificCategoryDto dto : normalized) {
            if (dto.getSpecificCategoryId() != null && existingById.containsKey(dto.getSpecificCategoryId())) {
                retainedIds.add(dto.getSpecificCategoryId());
            }
        }

        List<SpecificCategory> toRemove = existingList.stream()
                .filter(sc -> !retainedIds.contains(sc.getSpecificCategoryId()))
                .toList();
        if (!toRemove.isEmpty()) {
            List<Long> removedIds = toRemove.stream()
                    .map(SpecificCategory::getSpecificCategoryId)
                    .toList();
            productRepository.clearSpecificCategories(removedIds);
            specificCategoryRepository.deleteAll(toRemove);
            specificCategoryRepository.flush();
        }

        List<SpecificCategory> savedResult = new ArrayList<>();
        for (SpecificCategoryDto dto : normalized) {
            Long id = dto.getSpecificCategoryId();
            if (id != null && existingById.containsKey(id)) {
                SpecificCategory existing = existingById.get(id);
                existing.setName(dto.getName());
                savedResult.add(specificCategoryRepository.save(existing));
            } else {
                SpecificCategory created = SpecificCategory.builder()
                        .category(category)
                        .name(dto.getName())
                        .build();
                savedResult.add(specificCategoryRepository.save(created));
            }
        }

        return savedResult.stream()
                .sorted(Comparator.comparing(SpecificCategory::getName, String.CASE_INSENSITIVE_ORDER))
                .map(this::toSpecificDto)
                .toList();
    }

    private Category resolveParent(Long parentCategoryId, Long selfId) {
        if (parentCategoryId == null) {
            return null;
        }
        if (selfId != null && parentCategoryId.equals(selfId)) {
            throw new BadRequestException("Category cannot be its own parent.");
        }
        return categoryRepository.findById(parentCategoryId)
                .orElseThrow(() -> new ResourceNotFoundException("Parent category not found."));
    }

    private Map<Long, Long> toCountMap(List<Object[]> rows) {
        Map<Long, Long> map = new HashMap<>();
        for (Object[] row : rows) {
            if (row[0] != null && row[1] != null) {
                map.put(((Number) row[0]).longValue(), ((Number) row[1]).longValue());
            }
        }
        return map;
    }

    private SpecificCategoryDto toSpecificDto(SpecificCategory sc) {
        return SpecificCategoryDto.builder()
                .specificCategoryId(sc.getSpecificCategoryId())
                .name(sc.getName())
                .build();
    }

    private CategoryResponse toResponse(
            Category c,
            long activeCount,
            long totalCount,
            List<SpecificCategoryDto> specificCategories
    ) {
        return CategoryResponse.builder()
                .categoryId(c.getCategoryId())
                .categoryName(c.getCategoryName())
                .parentCategoryId(c.getParentCategory() != null ? c.getParentCategory().getCategoryId() : null)
                .productCount(activeCount)
                .totalProductCount(totalCount)
                .specificCategories(specificCategories)
                .build();
    }
}
