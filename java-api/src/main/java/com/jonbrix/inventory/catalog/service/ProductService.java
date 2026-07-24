package com.jonbrix.inventory.catalog.service;

import com.jonbrix.inventory.auth.model.User;
import com.jonbrix.inventory.auth.repository.UserRepository;
import com.jonbrix.inventory.catalog.dto.ProductDetailsResponse;
import com.jonbrix.inventory.catalog.dto.ProductPageResponse;
import com.jonbrix.inventory.catalog.dto.ProductPriceHistoryDto;
import com.jonbrix.inventory.catalog.dto.ProductRequest;
import com.jonbrix.inventory.catalog.dto.ProductResponse;
import com.jonbrix.inventory.catalog.model.Category;
import com.jonbrix.inventory.catalog.model.Product;
import com.jonbrix.inventory.catalog.model.ProductPriceHistory;
import com.jonbrix.inventory.catalog.model.SpecificCategory;
import com.jonbrix.inventory.catalog.model.Supplier;
import com.jonbrix.inventory.catalog.repository.CategoryRepository;
import com.jonbrix.inventory.catalog.repository.ProductPriceHistoryRepository;
import com.jonbrix.inventory.catalog.repository.ProductRepository;
import com.jonbrix.inventory.catalog.repository.SpecificCategoryRepository;
import com.jonbrix.inventory.catalog.repository.SupplierRepository;
import com.jonbrix.inventory.inventory.model.Inventory;
import com.jonbrix.inventory.inventory.repository.InventoryRepository;
import com.jonbrix.inventory.shared.audit.service.AuditRecorder;
import com.jonbrix.inventory.shared.exception.BadRequestException;
import com.jonbrix.inventory.shared.exception.ResourceNotFoundException;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Product catalog CRUD: listing, details (with price history), create/update, and
 * the archive/trash transitions. Bulk CSV import lives in
 * {@link ProductCsvImportService} and SKU codes come from {@link ProductSkuGenerator},
 * keeping this service focused on the product lifecycle itself.
 */
@Service
@RequiredArgsConstructor
public class ProductService {

    private static final int DEFAULT_REORDER_LEVEL = 10;

    private final ProductRepository productRepository;
    private final CategoryRepository categoryRepository;
    private final SpecificCategoryRepository specificCategoryRepository;
    private final SupplierRepository supplierRepository;
    private final InventoryRepository inventoryRepository;
    private final ProductPriceHistoryRepository priceHistoryRepository;
    private final UserRepository userRepository;
    private final AuditRecorder auditRecorder;
    private final ProductSkuGenerator skuGenerator;

    /**
     * Lists catalogue products (non-archived, non-service) with optional category,
     * status, and text filters, paged and sorted by newest first.
     *
     * @return the matching product page
     */
    @Transactional(readOnly = true)
    public ProductPageResponse listProducts(
            int page,
            int size,
            Long categoryId,
            String status,
            String search
    ) {
        int safePage = Math.max(1, page);
        int safeSize = Math.min(Math.max(1, size), 100);
        String statusFilter = normalizeStatusFilter(status);
        String query = search == null ? "" : search.trim().toLowerCase();

        Specification<Product> spec = (root, cq, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.isNull(root.get("deletedAt")));
            predicates.add(cb.isNull(root.get("purgedAt")));
            predicates.add(cb.notEqual(root.get("status"), "Archived"));
            predicates.add(cb.isFalse(root.get("isService")));

            if (categoryId != null) {
                predicates.add(cb.equal(root.get("category").get("categoryId"), categoryId));
            }
            if (statusFilter != null) {
                predicates.add(cb.equal(cb.lower(root.get("status")), statusFilter.toLowerCase()));
            }
            if (!query.isEmpty()) {
                String pattern = "%" + query + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("productName")), pattern),
                        cb.like(cb.lower(root.get("sku")), pattern)
                ));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        PageRequest pageable = PageRequest.of(
                safePage - 1,
                safeSize,
                Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("productId"))
        );

        Page<Product> result = productRepository.findAll(spec, pageable);
        List<Product> content = result.getContent();

        Map<Long, Inventory> inventoryMap = new HashMap<>();
        if (!content.isEmpty()) {
            List<Long> productIds = content.stream().map(Product::getProductId).toList();
            for (Inventory inv : inventoryRepository.findByProductProductIdIn(productIds)) {
                inventoryMap.put(inv.getProduct().getProductId(), inv);
            }
        }

        List<ProductResponse> items = content.stream()
                .map(p -> toResponse(p, inventoryMap.get(p.getProductId())))
                .toList();

        return ProductPageResponse.builder()
                .items(items)
                .page(safePage)
                .size(safeSize)
                .totalItems(result.getTotalElements())
                .totalPages(Math.max(1, result.getTotalPages()))
                .build();
    }

    /**
     * Returns a product's full details along with its stock level and a page of
     * unit-price change history.
     *
     * @param historyPage 1-based page of price history to return
     * @param historySize page size for the price history
     * @return the product details
     */
    @Transactional(readOnly = true)
    public ProductDetailsResponse getProductDetails(Long productId, int historyPage, int historySize) {
        Product product = productRepository.findActiveByIdWithRelations(productId)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found."));

        Inventory inventory = inventoryRepository.findByProductProductId(productId).orElse(null);

        int safePage = Math.max(1, historyPage);
        int safeSize = Math.min(Math.max(1, historySize), 50);

        Page<ProductPriceHistory> historyResult = priceHistoryRepository.findPageByProductId(
                productId,
                PageRequest.of(safePage - 1, safeSize)
        );

        List<ProductPriceHistoryDto> history = historyResult.getContent()
                .stream()
                .map(h -> ProductPriceHistoryDto.builder()
                        .historyId(h.getHistoryId())
                        .oldPrice(h.getOldPrice())
                        .newPrice(h.getNewPrice())
                        .changedByName(h.getChangedBy() != null ? h.getChangedBy().getFullName() : "System")
                        .changedAt(h.getChangedAt())
                        .build())
                .toList();

        return ProductDetailsResponse.builder()
                .productId(product.getProductId())
                .sku(product.getSku())
                .productName(product.getProductName())
                .categoryId(product.getCategory().getCategoryId())
                .categoryName(product.getCategory().getCategoryName())
                .specificCategoryId(
                        product.getSpecificCategory() != null
                                ? product.getSpecificCategory().getSpecificCategoryId()
                                : null
                )
                .specificCategoryName(
                        product.getSpecificCategory() != null
                                ? product.getSpecificCategory().getName()
                                : null
                )
                .supplierId(
                        product.getSupplier() != null ? product.getSupplier().getSupplierId() : null
                )
                .supplierName(
                        product.getSupplier() != null ? product.getSupplier().getSupplierName() : null
                )
                .unitPrice(product.getUnitPrice())
                .posPrice(product.getPosPrice())
                .unitOfMeasurement(product.getUnitOfMeasurement())
                .isService(product.getIsService())
                .status(product.getStatus())
                .stockQuantity(inventory != null ? inventory.getQuantity() : 0)
                .reorderLevel(inventory != null ? inventory.getReorderLevel() : DEFAULT_REORDER_LEVEL)
                .createdAt(product.getCreatedAt())
                .priceHistory(history)
                .historyPage(safePage)
                .historySize(safeSize)
                .historyTotalItems(historyResult.getTotalElements())
                .historyTotalPages(Math.max(1, historyResult.getTotalPages()))
                .build();
    }

    /**
     * Creates a product with a generated SKU, its inventory row, and an opening
     * price-history entry.
     *
     * @return the created product
     */
    @Transactional
    public ProductResponse createProduct(ProductRequest request, String actorUsername) {
        String name = request.getProductName().trim();
        Category category = categoryRepository.findById(request.getCategoryId())
                .orElseThrow(() -> new ResourceNotFoundException("Selected category not found."));

        SpecificCategory specificCategory = resolveSpecificCategory(
                request.getSpecificCategoryId(),
                category.getCategoryId()
        );

        Supplier supplier = resolveSupplier(request.getSupplierId());

        BigDecimal unitPrice = scaleMoney(request.getUnitPrice());
        BigDecimal posPrice = scaleMoney(request.getPosPrice());
        validatePrices(unitPrice, posPrice);

        boolean isService = Boolean.TRUE.equals(request.getIsService());
        int initialStock = isService ? 0 : (request.getInitialStock() != null ? request.getInitialStock() : 0);
        String unit = normalizeUnit(request.getUnitOfMeasurement());
        String status = normalizeStatus(request.getStatus());
        String sku = skuGenerator.generate(category.getCategoryName(), name);

        Product product = Product.builder()
                .sku(sku)
                .productName(name)
                .category(category)
                .specificCategory(specificCategory)
                .supplier(supplier)
                .unitPrice(unitPrice)
                .posPrice(posPrice)
                .unitOfMeasurement(unit)
                .isService(isService)
                .status(status)
                .build();

        Product saved = productRepository.save(product);

        Inventory inventory = Inventory.builder()
                .product(saved)
                .quantity(initialStock)
                .expected(initialStock)
                .actual(initialStock)
                .reorderLevel(DEFAULT_REORDER_LEVEL)
                .status("Active")
                .build();
        Inventory savedInventory = inventoryRepository.save(inventory);

        User actor = resolveActor(actorUsername);
        priceHistoryRepository.save(ProductPriceHistory.builder()
                .product(saved)
                .oldPrice(null)
                .newPrice(unitPrice)
                .changedBy(actor)
                .build());

        auditRecorder.record(actor, "CREATE_PRODUCT", "product", saved.getProductId(),
                "Created product: " + saved.getProductName() + " (" + saved.getSku() + ")");

        return toResponse(saved, savedInventory);
    }

    /**
     * Updates a product's editable fields and records a price-history entry when the
     * unit price changes.
     *
     * @return the updated product
     */
    @Transactional
    public ProductResponse updateProduct(Long productId, ProductRequest request, String actorUsername) {
        Product product = productRepository.findActiveByIdWithRelations(productId)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found."));

        String name = request.getProductName().trim();
        Category category = categoryRepository.findById(request.getCategoryId())
                .orElseThrow(() -> new ResourceNotFoundException("Selected category not found."));

        SpecificCategory specificCategory = resolveSpecificCategory(
                request.getSpecificCategoryId(),
                category.getCategoryId()
        );

        Supplier supplier = resolveSupplier(request.getSupplierId());

        BigDecimal oldUnitPrice = product.getUnitPrice();
        BigDecimal newUnitPrice = scaleMoney(request.getUnitPrice());
        BigDecimal newPosPrice = scaleMoney(request.getPosPrice());
        validatePrices(newUnitPrice, newPosPrice);

        product.setProductName(name);
        product.setCategory(category);
        product.setSpecificCategory(specificCategory);
        product.setSupplier(supplier);
        product.setUnitPrice(newUnitPrice);
        product.setPosPrice(newPosPrice);
        product.setUnitOfMeasurement(normalizeUnit(request.getUnitOfMeasurement()));
        if (request.getIsService() != null) {
            product.setIsService(request.getIsService());
        }
        if (request.getStatus() != null && !request.getStatus().isBlank()) {
            product.setStatus(normalizeStatus(request.getStatus()));
        }

        Product updated = productRepository.save(product);
        User actor = resolveActor(actorUsername);

        if (oldUnitPrice.compareTo(newUnitPrice) != 0) {
            priceHistoryRepository.save(ProductPriceHistory.builder()
                    .product(updated)
                    .oldPrice(oldUnitPrice)
                    .newPrice(newUnitPrice)
                    .changedBy(actor)
                    .build());
        }

        auditRecorder.record(actor, "UPDATE_PRODUCT", "product", productId,
                "Updated product: " + updated.getProductName() + " (" + updated.getSku() + ")");

        Inventory inventory = inventoryRepository.findByProductProductId(productId).orElse(null);
        return toResponse(updated, inventory);
    }

    /** Archives a product and its linked inventory row. */
    @Transactional
    public void archiveProduct(Long productId, String actorUsername) {
        Product product = productRepository.findActiveByIdWithRelations(productId)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found."));

        if ("Archived".equalsIgnoreCase(product.getStatus())) {
            throw new BadRequestException("Product is already archived.");
        }

        product.setStatus("Archived");
        productRepository.save(product);

        inventoryRepository.findByProductProductId(productId).ifPresent(inv -> {
            inv.setStatus("Archived");
            inventoryRepository.save(inv);
        });

        auditRecorder.recordByActor(actorUsername, "ARCHIVE_PRODUCT", "product", productId,
                "Archived product: " + product.getProductName() + " (" + product.getSku() + ")");
    }

    /** Moves a product and its linked inventory row to the Deleted Folder. */
    @Transactional
    public void moveToTrash(Long productId, String actorUsername) {
        Product product = productRepository.findActiveByIdWithRelations(productId)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found."));

        OffsetDateTime now = OffsetDateTime.now();
        product.setStatus("Deleted");
        product.setDeletedAt(now);
        productRepository.save(product);

        inventoryRepository.findByProductProductId(productId).ifPresent(inv -> {
            inv.setStatus("Deleted");
            inv.setDeletedAt(now);
            inventoryRepository.save(inv);
        });

        auditRecorder.recordByActor(actorUsername, "TRASH_PRODUCT", "product", productId,
                "Moved product to trash: " + product.getProductName() + " (" + product.getSku() + ")");
    }

    private SpecificCategory resolveSpecificCategory(Long specificCategoryId, Long categoryId) {
        if (specificCategoryId == null) {
            return null;
        }
        SpecificCategory sc = specificCategoryRepository.findById(specificCategoryId)
                .orElseThrow(() -> new ResourceNotFoundException("Selected specific category not found."));
        if (!sc.getCategory().getCategoryId().equals(categoryId)) {
            throw new BadRequestException("Selected specific category does not belong to the chosen category.");
        }
        return sc;
    }

    private Supplier resolveSupplier(Long supplierId) {
        return supplierRepository.findById(supplierId)
                .filter(s -> s.getDeletedAt() == null
                        && s.getPurgedAt() == null
                        && !"Archived".equalsIgnoreCase(s.getStatus()))
                .orElseThrow(() -> new ResourceNotFoundException("Selected supplier not found."));
    }

    private void validatePrices(BigDecimal unitPrice, BigDecimal posPrice) {
        if (unitPrice.compareTo(BigDecimal.ZERO) < 0) {
            throw new BadRequestException("Unit cost must be 0 or greater.");
        }
        if (posPrice.compareTo(BigDecimal.ZERO) < 0) {
            throw new BadRequestException("Retail price must be 0 or greater.");
        }
        if (posPrice.compareTo(unitPrice) < 0) {
            throw new BadRequestException("Retail price cannot be lower than unit cost.");
        }
    }

    private BigDecimal scaleMoney(BigDecimal value) {
        return (value == null ? BigDecimal.ZERO : value).setScale(2, RoundingMode.HALF_UP);
    }

    private String normalizeUnit(String raw) {
        if (raw == null || raw.isBlank()) {
            return "Piece";
        }
        return raw.trim();
    }

    private String normalizeStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            return "Active";
        }
        String trimmed = raw.trim();
        if ("Active".equalsIgnoreCase(trimmed)) {
            return "Active";
        }
        if ("Inactive".equalsIgnoreCase(trimmed)) {
            return "Inactive";
        }
        throw new BadRequestException("Status must be either Active or Inactive.");
    }

    private String normalizeStatusFilter(String raw) {
        if (raw == null || raw.isBlank() || "ALL".equalsIgnoreCase(raw.trim())) {
            return null;
        }
        return normalizeStatus(raw);
    }

    private ProductResponse toResponse(Product p, Inventory inv) {
        return ProductResponse.builder()
                .productId(p.getProductId())
                .sku(p.getSku())
                .productName(p.getProductName())
                .categoryId(p.getCategory().getCategoryId())
                .categoryName(p.getCategory().getCategoryName())
                .specificCategoryId(
                        p.getSpecificCategory() != null
                                ? p.getSpecificCategory().getSpecificCategoryId()
                                : null
                )
                .specificCategoryName(
                        p.getSpecificCategory() != null
                                ? p.getSpecificCategory().getName()
                                : null
                )
                .supplierId(p.getSupplier() != null ? p.getSupplier().getSupplierId() : null)
                .supplierName(p.getSupplier() != null ? p.getSupplier().getSupplierName() : null)
                .unitPrice(p.getUnitPrice())
                .posPrice(p.getPosPrice())
                .unitOfMeasurement(p.getUnitOfMeasurement())
                .isService(p.getIsService())
                .status(p.getStatus())
                .stockQuantity(inv != null ? inv.getQuantity() : 0)
                .reorderLevel(inv != null ? inv.getReorderLevel() : DEFAULT_REORDER_LEVEL)
                .createdAt(p.getCreatedAt())
                .build();
    }

    private User resolveActor(String actorUsername) {
        return actorUsername == null ? null
                : userRepository.findActiveByUsernameIgnoreCase(actorUsername).orElse(null);
    }
}
