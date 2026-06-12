package com.jonbrix.inventory.catalog.controller;

import com.jonbrix.inventory.catalog.dto.SupplierDetailsResponse;
import com.jonbrix.inventory.catalog.dto.SupplierPageResponse;
import com.jonbrix.inventory.catalog.dto.SupplierRequest;
import com.jonbrix.inventory.catalog.dto.SupplierResponse;
import com.jonbrix.inventory.catalog.service.SupplierService;
import com.jonbrix.inventory.shared.dto.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/suppliers")
@RequiredArgsConstructor
public class SupplierController {

    private final SupplierService supplierService;

    @GetMapping
    public ResponseEntity<ApiResponse<SupplierPageResponse>> listSuppliers(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String search
    ) {
        return ResponseEntity.ok(
                ApiResponse.ok(supplierService.listSuppliers(page, size, status, search))
        );
    }

    @GetMapping("/options")
    public ResponseEntity<ApiResponse<List<SupplierResponse>>> listActiveOptions() {
        return ResponseEntity.ok(ApiResponse.ok(supplierService.listActiveOptions()));
    }

    @GetMapping("/{supplierId}")
    public ResponseEntity<ApiResponse<SupplierDetailsResponse>> getSupplierDetails(
            @PathVariable Long supplierId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(supplierService.getSupplierDetails(supplierId)));
    }

    @PostMapping
    public ResponseEntity<ApiResponse<SupplierResponse>> createSupplier(
            @Valid @RequestBody SupplierRequest request,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        SupplierResponse created = supplierService.createSupplier(request, actor);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Supplier created successfully", created));
    }

    @PutMapping("/{supplierId}")
    public ResponseEntity<ApiResponse<SupplierResponse>> updateSupplier(
            @PathVariable Long supplierId,
            @Valid @RequestBody SupplierRequest request,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        SupplierResponse updated = supplierService.updateSupplier(supplierId, request, actor);
        return ResponseEntity.ok(ApiResponse.ok("Supplier updated successfully", updated));
    }

    @PutMapping("/{supplierId}/archive")
    public ResponseEntity<ApiResponse<Void>> archiveSupplier(
            @PathVariable Long supplierId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        supplierService.archiveSupplier(supplierId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Supplier archived successfully"));
    }

    @PutMapping("/{supplierId}/trash")
    public ResponseEntity<ApiResponse<Void>> moveToTrash(
            @PathVariable Long supplierId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        supplierService.moveToTrash(supplierId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Supplier moved to trash"));
    }
}
