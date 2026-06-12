package com.jonbrix.inventory.catalog.service;

import com.jonbrix.inventory.auth.model.User;
import com.jonbrix.inventory.auth.repository.UserRepository;
import com.jonbrix.inventory.catalog.dto.CategoryRequest;
import com.jonbrix.inventory.catalog.dto.CategoryResponse;
import com.jonbrix.inventory.catalog.model.Category;
import com.jonbrix.inventory.catalog.repository.CategoryRepository;
import com.jonbrix.inventory.catalog.repository.ProductRepository;
import com.jonbrix.inventory.shared.audit.model.AuditLog;
import com.jonbrix.inventory.shared.audit.repository.AuditLogRepository;
import com.jonbrix.inventory.shared.exception.BadRequestException;
import com.jonbrix.inventory.shared.exception.DuplicateResourceException;
import com.jonbrix.inventory.shared.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class CategoryService {

    private final CategoryRepository categoryRepository;
    private final ProductRepository productRepository;
    private final UserRepository userRepository;
    private final AuditLogRepository auditLogRepository;

    @Transactional(readOnly = true)
    public List<CategoryResponse> listCategories() {
        Map<Long, Long> activeCounts = toCountMap(productRepository.countActiveProductsByCategory());
        Map<Long, Long> totalCounts = toCountMap(productRepository.countAllProductsByCategory());

        return categoryRepository.findAllByOrderByCategoryNameAsc().stream()
                .map(c -> toResponse(
                        c,
                        activeCounts.getOrDefault(c.getCategoryId(), 0L),
                        totalCounts.getOrDefault(c.getCategoryId(), 0L)
                ))
                .toList();
    }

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
        recordAudit(actorUsername, "CREATE_CATEGORY", saved.getCategoryId(),
                "Created category: " + saved.getCategoryName());
        return toResponse(saved, 0L, 0L);
    }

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
        long activeCount = toCountMap(productRepository.countActiveProductsByCategory())
                .getOrDefault(categoryId, 0L);
        long totalCount = productRepository.countByCategoryCategoryId(categoryId);

        recordAudit(actorUsername, "UPDATE_CATEGORY", categoryId,
                "Updated category: " + updated.getCategoryName());
        return toResponse(updated, activeCount, totalCount);
    }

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
            recordAudit(actorUsername, "REASSIGN_CATEGORY_PRODUCTS", categoryId,
                    "Moved " + movedCount + " product(s) from '" + category.getCategoryName()
                            + "' to '" + target.getCategoryName() + "'");
        }

        categoryRepository.clearParentReference(categoryId);
        categoryRepository.delete(category);
        recordAudit(actorUsername, "DELETE_CATEGORY", categoryId,
                "Deleted category: " + category.getCategoryName());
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

    private CategoryResponse toResponse(Category c, long activeCount, long totalCount) {
        return CategoryResponse.builder()
                .categoryId(c.getCategoryId())
                .categoryName(c.getCategoryName())
                .parentCategoryId(c.getParentCategory() != null ? c.getParentCategory().getCategoryId() : null)
                .productCount(activeCount)
                .totalProductCount(totalCount)
                .build();
    }

    private void recordAudit(String actorUsername, String action, Long entityId, String details) {
        User actor = actorUsername == null ? null
                : userRepository.findActiveByUsernameIgnoreCase(actorUsername).orElse(null);
        auditLogRepository.save(AuditLog.builder()
                .user(actor)
                .action(action)
                .entityType("category")
                .entityId(entityId)
                .details(details)
                .build());
    }
}
