package com.jonbrix.inventory.catalog.controller;

import com.jonbrix.inventory.catalog.dto.ProductBulkImportResponse;
import com.jonbrix.inventory.catalog.dto.ProductDetailsResponse;
import com.jonbrix.inventory.catalog.dto.ProductPageResponse;
import com.jonbrix.inventory.catalog.dto.ProductRequest;
import com.jonbrix.inventory.catalog.dto.ProductResponse;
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

@RestController
@RequestMapping("/api/products")
@RequiredArgsConstructor
public class ProductController {

    private final ProductService productService;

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

    @PutMapping("/{productId}/archive")
    public ResponseEntity<ApiResponse<Void>> archiveProduct(
            @PathVariable Long productId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        productService.archiveProduct(productId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Product archived successfully"));
    }

    @PutMapping("/{productId}/trash")
    public ResponseEntity<ApiResponse<Void>> moveToTrash(
            @PathVariable Long productId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        productService.moveToTrash(productId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Product moved to trash"));
    }

    @GetMapping("/import/template")
    public ResponseEntity<byte[]> downloadImportTemplate() {
        byte[] csvBytes = productService.generateCsvTemplate();
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(new MediaType("text", "csv", StandardCharsets.UTF_8));
        headers.setContentDisposition(
                ContentDisposition.attachment()
                        .filename("jonbrix-products-template.csv")
                        .build()
        );
        return new ResponseEntity<>(csvBytes, headers, HttpStatus.OK);
    }

    @PostMapping(value = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ApiResponse<ProductBulkImportResponse>> importProductsCsv(
            @RequestParam("file") MultipartFile file,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        ProductBulkImportResponse result = productService.importProductsCsv(file, actor);
        String msg = result.getFailedCount() == 0
                ? "Imported " + result.getImportedCount() + " product(s) successfully"
                : "Imported " + result.getImportedCount() + " product(s) with "
                        + result.getFailedCount() + " skipped row(s)";
        return ResponseEntity.ok(ApiResponse.ok(msg, result));
    }
}
