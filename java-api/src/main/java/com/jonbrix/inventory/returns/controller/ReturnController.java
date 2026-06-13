package com.jonbrix.inventory.returns.controller;

import com.jonbrix.inventory.returns.dto.CreateCustomerReturnRequest;
import com.jonbrix.inventory.returns.dto.CreateSupplierReturnRequest;
import com.jonbrix.inventory.returns.dto.CustomerReturnDetailsResponse;
import com.jonbrix.inventory.returns.dto.ReturnableInvoiceOption;
import com.jonbrix.inventory.returns.dto.SupplierReturnDetailsResponse;
import com.jonbrix.inventory.returns.service.ReturnManagementService;
import com.jonbrix.inventory.shared.dto.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/orders")
@RequiredArgsConstructor
public class ReturnController {

    private final ReturnManagementService returnManagementService;

    // ── Supplier Returns ────────────────────────────────────────────────────────

    @GetMapping("/supplier-returns/{returnId}")
    public ResponseEntity<ApiResponse<SupplierReturnDetailsResponse>> getSupplierReturnDetails(
            @PathVariable Long returnId
    ) {
        return ResponseEntity.ok(
                ApiResponse.ok(returnManagementService.getSupplierReturnDetails(returnId))
        );
    }

    @PostMapping("/supplier-returns")
    public ResponseEntity<ApiResponse<SupplierReturnDetailsResponse>> createSupplierReturn(
            @Valid @RequestBody CreateSupplierReturnRequest request,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        SupplierReturnDetailsResponse created = returnManagementService.createSupplierReturn(request, actor);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Supplier return created successfully", created));
    }

    @PutMapping("/supplier-returns/{returnId}/approve")
    public ResponseEntity<ApiResponse<SupplierReturnDetailsResponse>> approveSupplierReturn(
            @PathVariable Long returnId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        return ResponseEntity.ok(ApiResponse.ok(
                "Supplier return approved",
                returnManagementService.approveSupplierReturn(returnId, actor)
        ));
    }

    @PutMapping("/supplier-returns/{returnId}/reject")
    public ResponseEntity<ApiResponse<SupplierReturnDetailsResponse>> rejectSupplierReturn(
            @PathVariable Long returnId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        return ResponseEntity.ok(ApiResponse.ok(
                "Supplier return rejected",
                returnManagementService.rejectSupplierReturn(returnId, actor)
        ));
    }

    @PutMapping("/supplier-returns/{returnId}/archive")
    public ResponseEntity<ApiResponse<Void>> archiveSupplierReturn(
            @PathVariable Long returnId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        returnManagementService.archiveSupplierReturn(returnId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Supplier return archived"));
    }

    @PutMapping("/supplier-returns/{returnId}/trash")
    public ResponseEntity<ApiResponse<Void>> moveSupplierReturnToTrash(
            @PathVariable Long returnId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        returnManagementService.moveSupplierReturnToTrash(returnId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Supplier return moved to trash"));
    }

    // ── Customer Returns ────────────────────────────────────────────────────────

    @GetMapping("/customer-returns/invoices")
    public ResponseEntity<ApiResponse<List<ReturnableInvoiceOption>>> listReturnableInvoices() {
        return ResponseEntity.ok(ApiResponse.ok(returnManagementService.listReturnableInvoices()));
    }

    @GetMapping("/customer-returns/{returnId}")
    public ResponseEntity<ApiResponse<CustomerReturnDetailsResponse>> getCustomerReturnDetails(
            @PathVariable Long returnId
    ) {
        return ResponseEntity.ok(
                ApiResponse.ok(returnManagementService.getCustomerReturnDetails(returnId))
        );
    }

    @PostMapping("/customer-returns")
    public ResponseEntity<ApiResponse<CustomerReturnDetailsResponse>> createCustomerReturn(
            @Valid @RequestBody CreateCustomerReturnRequest request,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        CustomerReturnDetailsResponse created = returnManagementService.createCustomerReturn(request, actor);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Customer return created successfully", created));
    }

    @PutMapping("/customer-returns/{returnId}/approve")
    public ResponseEntity<ApiResponse<CustomerReturnDetailsResponse>> approveCustomerReturn(
            @PathVariable Long returnId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        return ResponseEntity.ok(ApiResponse.ok(
                "Customer return approved",
                returnManagementService.approveCustomerReturn(returnId, actor)
        ));
    }

    @PutMapping("/customer-returns/{returnId}/reject")
    public ResponseEntity<ApiResponse<CustomerReturnDetailsResponse>> rejectCustomerReturn(
            @PathVariable Long returnId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        return ResponseEntity.ok(ApiResponse.ok(
                "Customer return rejected",
                returnManagementService.rejectCustomerReturn(returnId, actor)
        ));
    }

    @PutMapping("/customer-returns/{returnId}/archive")
    public ResponseEntity<ApiResponse<Void>> archiveCustomerReturn(
            @PathVariable Long returnId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        returnManagementService.archiveCustomerReturn(returnId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Customer return archived"));
    }

    @PutMapping("/customer-returns/{returnId}/trash")
    public ResponseEntity<ApiResponse<Void>> moveCustomerReturnToTrash(
            @PathVariable Long returnId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        returnManagementService.moveCustomerReturnToTrash(returnId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Customer return moved to trash"));
    }
}
