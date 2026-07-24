package com.jonbrix.inventory.catalog.controller;

import com.jonbrix.inventory.catalog.dto.ProductBulkImportResponse;
import com.jonbrix.inventory.catalog.dto.ProductDetailsResponse;
import com.jonbrix.inventory.catalog.dto.ProductPageResponse;
import com.jonbrix.inventory.catalog.dto.ProductRequest;
import com.jonbrix.inventory.catalog.dto.ProductResponse;
import com.jonbrix.inventory.catalog.service.ProductCsvImportService;
import com.jonbrix.inventory.catalog.service.ProductService;
import com.jonbrix.inventory.shared.dto.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;

/**
 * REST endpoints for the product catalog: listing, details, CRUD, archive/trash,
 * and CSV bulk import. Delegates product lifecycle work to {@link ProductService}
 * and CSV import/template concerns to {@link ProductCsvImportService}.
 */
@RestController
@RequestMapping("/api/products")
@RequiredArgsConstructor
public class ProductController {

    private final ProductService productService;
    private final ProductCsvImportService productCsvImportService;

    /** Lists products with pagination and optional category/status/search filters. */
    @GetMapping
    public ResponseEntity<ApiResponse<ProductPageResponse>> listProducts(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(required = false) Long categoryId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String search
    ) {
        return ResponseEntity.ok(
                ApiResponse.ok(productService.listProducts(page, size, categoryId, status, search))
        );
    }

    /** Returns full product details, including a page of its price history. */
    @GetMapping("/{productId}")
    public ResponseEntity<ApiResponse<ProductDetailsResponse>> getProductDetails(
            @PathVariable Long productId,
            @RequestParam(defaultValue = "1") int historyPage,
            @RequestParam(defaultValue = "10") int historySize
    ) {
        return ResponseEntity.ok(
                ApiResponse.ok(productService.getProductDetails(productId, historyPage, historySize))
        );
    }

    /** Creates a new product and returns the created record. */
    @PostMapping
    public ResponseEntity<ApiResponse<ProductResponse>> createProduct(
            @Valid @RequestBody ProductRequest request,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        ProductResponse created = productService.createProduct(request, actor);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Product created successfully", created));
    }

    /** Updates an existing product and returns the updated record. */
    @PutMapping("/{productId}")
    public ResponseEntity<ApiResponse<ProductResponse>> updateProduct(
            @PathVariable Long productId,
            @Valid @RequestBody ProductRequest request,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        ProductResponse updated = productService.updateProduct(productId, request, actor);
        return ResponseEntity.ok(ApiResponse.ok("Product updated successfully", updated));
    }

    /** Moves a product to the Archived state. */
    @PutMapping("/{productId}/archive")
    public ResponseEntity<ApiResponse<Void>> archiveProduct(
            @PathVariable Long productId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        productService.archiveProduct(productId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Product archived successfully"));
    }

    /** Moves a product to Trash (soft delete). */
    @PutMapping("/{productId}/trash")
    public ResponseEntity<ApiResponse<Void>> moveToTrash(
            @PathVariable Long productId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        productService.moveToTrash(productId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Product moved to trash"));
    }

    /** Downloads the CSV import template pre-filled with a valid sample row. */
    @GetMapping("/import/template")
    public ResponseEntity<byte[]> downloadImportTemplate() {
        byte[] csvBytes = productCsvImportService.generateCsvTemplate();
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(new MediaType("text", "csv", StandardCharsets.UTF_8));
        headers.setContentDisposition(
                ContentDisposition.attachment()
                        .filename("jonbrix-products-template.csv")
                        .build()
        );
        return new ResponseEntity<>(csvBytes, headers, HttpStatus.OK);
    }

    /** Validates and bulk-imports products from an uploaded CSV file (all-or-nothing). */
    @PostMapping(value = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ApiResponse<ProductBulkImportResponse>> importProductsCsv(
            @RequestParam("file") MultipartFile file,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        ProductBulkImportResponse result = productCsvImportService.importProductsCsv(file, actor);
        String msg = result.getFailedCount() == 0
                ? "Imported " + result.getImportedCount() + " product(s) successfully"
                : "Validation failed with " + result.getFailedCount()
                        + " error(s). No products were saved.";
        return ResponseEntity.ok(ApiResponse.ok(msg, result));
    }
}
