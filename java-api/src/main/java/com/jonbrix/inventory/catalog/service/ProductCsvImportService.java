package com.jonbrix.inventory.catalog.service;

import com.jonbrix.inventory.auth.model.User;
import com.jonbrix.inventory.auth.repository.UserRepository;
import com.jonbrix.inventory.catalog.dto.ProductBulkImportResponse;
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
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Bulk product import and template export: builds the CSV template, parses an
 * uploaded file, validates every row (all-or-nothing), and persists the accepted
 * products with their inventory and price-history rows. Split out of
 * {@link ProductService} so CSV parsing stays single-purpose.
 */
@Service
@RequiredArgsConstructor
public class ProductCsvImportService {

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
    private final AuditRecorder auditRecorder;
    private final ProductSkuGenerator skuGenerator;

    /** Builds the downloadable CSV import template pre-filled with a valid sample row. */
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

    /**
     * Validates and imports a products CSV. The import is all-or-nothing: if any
     * row has an error, nothing is saved and the errors are returned instead.
     *
     * @param file          the uploaded CSV file
     * @param actorUsername the acting user, used for price history and the audit log
     * @return the import result (imported count, or the list of row errors)
     */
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
            String sku = skuGenerator.generate(row.category().getCategoryName(), row.productName());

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

        auditRecorder.record(actor, "BULK_IMPORT_PRODUCTS", "product", null,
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
            BigDecimal val = new BigDecimal(cleaned).setScale(2, RoundingMode.HALF_UP);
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

    private User resolveActor(String actorUsername) {
        return actorUsername == null ? null
                : userRepository.findActiveByUsernameIgnoreCase(actorUsername).orElse(null);
    }
}
