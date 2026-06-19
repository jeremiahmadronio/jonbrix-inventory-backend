package com.jonbrix.inventory.catalog.service;

import com.jonbrix.inventory.auth.model.User;
import com.jonbrix.inventory.auth.repository.UserRepository;
import com.jonbrix.inventory.catalog.dto.ProductBulkImportResponse;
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
import com.jonbrix.inventory.shared.audit.model.AuditLog;
import com.jonbrix.inventory.shared.audit.repository.AuditLogRepository;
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
import org.springframework.web.multipart.MultipartFile;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class ProductService {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int DEFAULT_REORDER_LEVEL = 10;
    private static final int MAX_IMPORT_ROWS = 500;
    private static final long MAX_IMPORT_BYTES = 2L * 1024 * 1024;
    private static final List<String> CSV_HEADERS = List.of(
            "Product Name",
            "Category",
            "Specific Category",
            "Supplier",
            "Unit",
            "Unit Cost",
            "Retail Price",
            "Initial Stock",
            "Status"
    );

    private final ProductRepository productRepository;
    private final CategoryRepository categoryRepository;
    private final SpecificCategoryRepository specificCategoryRepository;
    private final SupplierRepository supplierRepository;
    private final InventoryRepository inventoryRepository;
    private final ProductPriceHistoryRepository priceHistoryRepository;
    private final UserRepository userRepository;
    private final AuditLogRepository auditLogRepository;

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
        String sku = generateUniqueSku(category.getCategoryName(), name);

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

        recordAudit(actor, "CREATE_PRODUCT", saved.getProductId(),
                "Created product: " + saved.getProductName() + " (" + saved.getSku() + ")");

        return toResponse(saved, savedInventory);
    }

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

        recordAudit(actor, "UPDATE_PRODUCT", productId,
                "Updated product: " + updated.getProductName() + " (" + updated.getSku() + ")");

        Inventory inventory = inventoryRepository.findByProductProductId(productId).orElse(null);
        return toResponse(updated, inventory);
    }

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

        recordAudit(resolveActor(actorUsername), "ARCHIVE_PRODUCT", productId,
                "Archived product: " + product.getProductName() + " (" + product.getSku() + ")");
    }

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

        recordAudit(resolveActor(actorUsername), "TRASH_PRODUCT", productId,
                "Moved product to trash: " + product.getProductName() + " (" + product.getSku() + ")");
    }

    @Transactional(readOnly = true)
    public byte[] generateCsvTemplate() {
        List<Category> categories = categoryRepository.findAllByOrderByCategoryNameAsc();
        List<Supplier> suppliers = supplierRepository.findAllActiveOnly();

        String sampleCategory = categories.isEmpty()
                ? "Brake System"
                : categories.get(0).getCategoryName();

        String sampleSpecific = "";
        if (!categories.isEmpty()) {
            List<SpecificCategory> subs = specificCategoryRepository
                    .findByCategoryCategoryIdOrderByNameAsc(categories.get(0).getCategoryId());
            if (!subs.isEmpty()) {
                sampleSpecific = subs.get(0).getName();
            }
        }

        String sampleSupplier = suppliers.isEmpty()
                ? "Sample Supplier"
                : suppliers.get(0).getSupplierName();

        StringBuilder sb = new StringBuilder();
        sb.append('\uFEFF');
        sb.append(String.join(",", CSV_HEADERS)).append("\r\n");
        sb.append(String.join(",",
                escapeCsv("Sample Brake Pad"),
                escapeCsv(sampleCategory),
                escapeCsv(sampleSpecific),
                escapeCsv(sampleSupplier),
                escapeCsv("Piece"),
                "250.00",
                "350.00",
                "20",
                "Active"
        )).append("\r\n");

        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    @Transactional
    public ProductBulkImportResponse importProductsCsv(MultipartFile file, String actorUsername) {
        if (file == null || file.isEmpty()) {
            throw new BadRequestException("Please select a CSV file to import.");
        }
        if (file.getSize() > MAX_IMPORT_BYTES) {
            throw new BadRequestException("CSV file must not exceed 2 MB.");
        }
        String originalName = file.getOriginalFilename();
        if (originalName != null && !originalName.toLowerCase().endsWith(".csv")) {
            throw new BadRequestException("Only .csv files are supported.");
        }

        List<String> lines = readCsvLines(file);
        if (lines.isEmpty()) {
            throw new BadRequestException("The uploaded CSV file is empty.");
        }

        List<String> headers = parseCsvRow(stripBom(lines.get(0)));
        if (!headersMatchTemplate(headers)) {
            throw new BadRequestException(
                    "Invalid CSV template. Expected columns: " + String.join(", ", CSV_HEADERS)
            );
        }

        Map<String, Category> categoryByName = new HashMap<>();
        for (Category c : categoryRepository.findAllByOrderByCategoryNameAsc()) {
            categoryByName.put(c.getCategoryName().trim().toLowerCase(), c);
        }

        Map<String, SpecificCategory> specificByKey = new HashMap<>();
        for (SpecificCategory sc : specificCategoryRepository.findAllByOrderByNameAsc()) {
            String key = sc.getCategory().getCategoryId() + "|" + sc.getName().trim().toLowerCase();
            specificByKey.put(key, sc);
        }

        Map<String, Supplier> supplierByName = new HashMap<>();
        for (Supplier s : supplierRepository.findAllActive()) {
            supplierByName.put(s.getSupplierName().trim().toLowerCase(), s);
        }

        User actor = resolveActor(actorUsername);
        List<ProductBulkImportResponse.RowError> errors = new ArrayList<>();
        List<ValidatedImportRow> validRows = new ArrayList<>();
        int totalRows = 0;

        for (int i = 1; i < lines.size(); i++) {
            String rawLine = lines.get(i);
            if (rawLine == null || rawLine.trim().isEmpty()) {
                continue;
            }
            List<String> cols = parseCsvRow(rawLine);
            if (isBlankRow(cols)) {
                continue;
            }

            totalRows++;
            if (totalRows > MAX_IMPORT_ROWS) {
                throw new BadRequestException(
                        "Import is limited to " + MAX_IMPORT_ROWS + " rows per upload."
                );
            }

            int rowNumber = i + 1;
            String productName = getCol(cols, 0);
            String categoryName = getCol(cols, 1);
            String specificName = getCol(cols, 2);
            String supplierName = getCol(cols, 3);
            String unit = getCol(cols, 4);
            String unitCostRaw = getCol(cols, 5);
            String retailPriceRaw = getCol(cols, 6);
            String stockRaw = getCol(cols, 7);
            String statusRaw = getCol(cols, 8);
            String displayProduct = productName.isEmpty() ? "(blank)" : productName;

            int errorsBeforeRow = errors.size();

            // 1. Product Name (required)
            if (productName.isEmpty()) {
                errors.add(rowError(rowNumber, "Product Name", displayProduct, "Product Name is required."));
            } else if (productName.length() > 120) {
                errors.add(rowError(rowNumber, "Product Name", displayProduct, "Must not exceed 120 characters."));
            }

            // 2. Category (required, must exist in DB)
            Category category = null;
            if (categoryName.isEmpty()) {
                errors.add(rowError(rowNumber, "Category", displayProduct, "Category is required."));
            } else {
                category = categoryByName.get(categoryName.toLowerCase());
                if (category == null) {
                    errors.add(rowError(rowNumber, "Category", displayProduct,
                            "Category '" + categoryName + "' does not exist."));
                }
            }

            // 3. Specific Category (optional; if filled, must belong to selected Category)
            SpecificCategory specificCategory = null;
            if (!specificName.isEmpty() && category != null) {
                String scKey = category.getCategoryId() + "|" + specificName.toLowerCase();
                specificCategory = specificByKey.get(scKey);
                if (specificCategory == null) {
                    errors.add(rowError(rowNumber, "Specific Category", displayProduct,
                            "Specific Category '" + specificName + "' does not belong to '"
                                    + category.getCategoryName() + "'."));
                }
            }

            // 4. Supplier (required, must exist in DB)
            Supplier supplier = null;
            if (supplierName.isEmpty()) {
                errors.add(rowError(rowNumber, "Supplier", displayProduct, "Supplier is required."));
            } else {
                supplier = supplierByName.get(supplierName.toLowerCase());
                if (supplier == null) {
                    errors.add(rowError(rowNumber, "Supplier", displayProduct,
                            "Supplier '" + supplierName + "' does not exist."));
                }
            }

            // 5. Unit (required)
            if (unit.isEmpty()) {
                errors.add(rowError(rowNumber, "Unit", displayProduct, "Unit is required."));
            } else if (unit.length() > 30) {
                errors.add(rowError(rowNumber, "Unit", displayProduct, "Must not exceed 30 characters."));
            }

            // 6. Unit Cost (required, number >= 0, no letters)
            BigDecimal unitPrice = null;
            if (unitCostRaw.isEmpty()) {
                errors.add(rowError(rowNumber, "Unit Cost", displayProduct, "Unit Cost is required."));
            } else {
                BigDecimal parsed = parseNonNegativeMoney(unitCostRaw);
                if (parsed == null) {
                    errors.add(rowError(rowNumber, "Unit Cost", displayProduct,
                            "Must be a valid number 0 or higher (no letters)."));
                } else {
                    unitPrice = parsed;
                }
            }

            // 7. Retail Price (required, number >= 0, no letters)
            BigDecimal posPrice = null;
            if (retailPriceRaw.isEmpty()) {
                errors.add(rowError(rowNumber, "Retail Price", displayProduct, "Retail Price is required."));
            } else {
                BigDecimal parsed = parseNonNegativeMoney(retailPriceRaw);
                if (parsed == null) {
                    errors.add(rowError(rowNumber, "Retail Price", displayProduct,
                            "Must be a valid number 0 or higher (no letters)."));
                } else {
                    posPrice = parsed;
                }
            }

            // 8. Initial Stock (required, whole number >= 0)
            Integer initialStock = null;
            if (stockRaw.isEmpty()) {
                errors.add(rowError(rowNumber, "Initial Stock", displayProduct, "Initial Stock is required."));
            } else {
                Integer parsed = parseNonNegativeWholeNumber(stockRaw);
                if (parsed == null) {
                    errors.add(rowError(rowNumber, "Initial Stock", displayProduct,
                            "Must be a whole number 0 or higher."));
                } else {
                    initialStock = parsed;
                }
            }

            // 9. Status (required, Active or Inactive only)
            String status = null;
            if (statusRaw.isEmpty()) {
                errors.add(rowError(rowNumber, "Status", displayProduct, "Status is required."));
            } else if ("Active".equalsIgnoreCase(statusRaw)) {
                status = "Active";
            } else if ("Inactive".equalsIgnoreCase(statusRaw)) {
                status = "Inactive";
            } else {
                errors.add(rowError(rowNumber, "Status", displayProduct,
                        "Status must be Active or Inactive only."));
            }

            if (errors.size() == errorsBeforeRow) {
                validRows.add(new ValidatedImportRow(
                        productName,
                        category,
                        specificCategory,
                        supplier,
                        unit,
                        unitPrice,
                        posPrice,
                        initialStock,
                        status
                ));
            }
        }

        if (totalRows == 0) {
            throw new BadRequestException("No product rows found in the uploaded file.");
        }

        // All-or-nothing: if any row has an error, save nothing.
        if (!errors.isEmpty()) {
            return ProductBulkImportResponse.builder()
                    .totalRows(totalRows)
                    .importedCount(0)
                    .failedCount(errors.size())
                    .errors(errors)
                    .build();
        }

        int importedCount = 0;
        for (ValidatedImportRow row : validRows) {
            boolean isService = "Service".equalsIgnoreCase(row.unit());
            int stockQty = isService ? 0 : row.initialStock();
            String sku = generateUniqueSku(row.category().getCategoryName(), row.productName());

            Product saved = productRepository.save(Product.builder()
                    .sku(sku)
                    .productName(row.productName())
                    .category(row.category())
                    .specificCategory(row.specificCategory())
                    .supplier(row.supplier())
                    .unitPrice(row.unitPrice())
                    .posPrice(row.posPrice())
                    .unitOfMeasurement(row.unit())
                    .isService(isService)
                    .status(row.status())
                    .build());

            inventoryRepository.save(Inventory.builder()
                    .product(saved)
                    .quantity(stockQty)
                    .expected(stockQty)
                    .actual(stockQty)
                    .reorderLevel(DEFAULT_REORDER_LEVEL)
                    .status("Active")
                    .build());

            priceHistoryRepository.save(ProductPriceHistory.builder()
                    .product(saved)
                    .oldPrice(null)
                    .newPrice(row.unitPrice())
                    .changedBy(actor)
                    .build());

            importedCount++;
        }

        recordAudit(actor, "BULK_IMPORT_PRODUCTS", null,
                "Imported " + importedCount + " product(s) via bulk upload");

        return ProductBulkImportResponse.builder()
                .totalRows(totalRows)
                .importedCount(importedCount)
                .failedCount(0)
                .errors(List.of())
                .build();
    }

    private record ValidatedImportRow(
            String productName,
            Category category,
            SpecificCategory specificCategory,
            Supplier supplier,
            String unit,
            BigDecimal unitPrice,
            BigDecimal posPrice,
            int initialStock,
            String status
    ) {
    }

    private ProductBulkImportResponse.RowError rowError(
            int rowNumber,
            String column,
            String productName,
            String reason
    ) {
        return ProductBulkImportResponse.RowError.builder()
                .rowNumber(rowNumber)
                .column(column)
                .productName(productName)
                .reason(reason)
                .build();
    }

    private boolean isBlankRow(List<String> cols) {
        for (String col : cols) {
            if (col != null && !col.trim().isEmpty()) {
                return false;
            }
        }
        return true;
    }

    private BigDecimal parseNonNegativeMoney(String raw) {
        String cleaned = raw.trim().replace("₱", "").replace(",", "").trim();
        if (!cleaned.matches("^\\d+(\\.\\d+)?$")) {
            return null;
        }
        try {
            BigDecimal val = scaleMoney(new BigDecimal(cleaned));
            return val.compareTo(BigDecimal.ZERO) >= 0 ? val : null;
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private Integer parseNonNegativeWholeNumber(String raw) {
        String cleaned = raw.trim().replace(",", "");
        if (!cleaned.matches("^\\d+$")) {
            return null;
        }
        try {
            return Integer.parseInt(cleaned);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private List<String> readCsvLines(MultipartFile file) {
        List<String> lines = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                lines.add(line);
            }
        } catch (IOException ex) {
            throw new BadRequestException("Unable to read the uploaded CSV file.");
        }
        return lines;
    }

    private String stripBom(String value) {
        if (value != null && value.startsWith("\uFEFF")) {
            return value.substring(1);
        }
        return value;
    }

    private boolean headersMatchTemplate(List<String> headers) {
        if (headers.size() < CSV_HEADERS.size()) {
            return false;
        }
        for (int i = 0; i < CSV_HEADERS.size(); i++) {
            if (!CSV_HEADERS.get(i).equalsIgnoreCase(headers.get(i).trim())) {
                return false;
            }
        }
        return true;
    }

    private List<String> parseCsvRow(String line) {
        List<String> result = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inQuotes = false;
        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (ch == '"') {
                if (inQuotes && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    current.append('"');
                    i++;
                } else {
                    inQuotes = !inQuotes;
                }
            } else if (ch == ',' && !inQuotes) {
                result.add(current.toString().trim());
                current.setLength(0);
            } else {
                current.append(ch);
            }
        }
        result.add(current.toString().trim());
        return result;
    }

    private String getCol(List<String> cols, int index) {
        if (index >= cols.size() || cols.get(index) == null) {
            return "";
        }
        return cols.get(index).trim();
    }

    private String escapeCsv(String value) {
        if (value == null) return "";
        if (value.contains(",") || value.contains("\"") || value.contains("\n")) {
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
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

    private String generateUniqueSku(String categoryName, String productName) {
        String catCode = toAlphaNumPrefix(categoryName, 3, "GEN");
        String nameCode = toAlphaNumPrefix(productName, 4, "ITEM");

        for (int attempt = 0; attempt < 20; attempt++) {
            int suffix = 1000 + RANDOM.nextInt(9000);
            String candidate = catCode + "-" + nameCode + "-" + suffix;
            if (!productRepository.existsBySkuIgnoreCaseAndDeletedAtIsNullAndPurgedAtIsNull(candidate)) {
                return candidate;
            }
        }
        return catCode + "-" + nameCode + "-" + (System.currentTimeMillis() % 100000);
    }

    private String toAlphaNumPrefix(String value, int length, String fallback) {
        if (value == null) {
            return fallback;
        }
        String cleaned = value.replaceAll("[^A-Za-z0-9]", "").toUpperCase();
        if (cleaned.isEmpty()) {
            return fallback;
        }
        return cleaned.length() >= length ? cleaned.substring(0, length) : cleaned;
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

    private void recordAudit(User actor, String action, Long entityId, String details) {
        auditLogRepository.save(AuditLog.builder()
                .user(actor)
                .action(action)
                .entityType("product")
                .entityId(entityId)
                .details(details)
                .build());
    }
}
