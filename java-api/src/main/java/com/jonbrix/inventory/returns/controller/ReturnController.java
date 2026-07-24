package com.jonbrix.inventory.returns.controller;

import com.jonbrix.inventory.returns.dto.CreateCustomerReturnRequest;
import com.jonbrix.inventory.returns.dto.CreateSupplierReturnRequest;
import com.jonbrix.inventory.returns.dto.CustomerReturnDetailsResponse;
import com.jonbrix.inventory.returns.dto.ReturnableInvoiceOption;
import com.jonbrix.inventory.returns.dto.SupplierReturnDetailsResponse;
import com.jonbrix.inventory.returns.service.CustomerReturnService;
import com.jonbrix.inventory.returns.service.SupplierReturnService;
import com.jonbrix.inventory.shared.dto.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * REST endpoints for supplier and customer returns. Supplier-return work is
 * delegated to {@link SupplierReturnService}; customer-return work to
 * {@link CustomerReturnService}.
 */
@RestController
@RequestMapping("/api/orders")
@RequiredArgsConstructor
public class ReturnController {

    private final SupplierReturnService supplierReturnService;
    private final CustomerReturnService customerReturnService;

    // ── Supplier Returns ────────────────────────────────────────────────────────

    /** Returns the details of a single supplier return. */
    @GetMapping("/supplier-returns/{returnId}")
    public ResponseEntity<ApiResponse<SupplierReturnDetailsResponse>> getSupplierReturnDetails(
            @PathVariable Long returnId
    ) {
        return ResponseEntity.ok(
                ApiResponse.ok(supplierReturnService.getSupplierReturnDetails(returnId))
        );
    }

    /** Creates a supplier return. */
    @PostMapping("/supplier-returns")
    public ResponseEntity<ApiResponse<SupplierReturnDetailsResponse>> createSupplierReturn(
            @Valid @RequestBody CreateSupplierReturnRequest request,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        SupplierReturnDetailsResponse created = supplierReturnService.createSupplierReturn(request, actor);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Supplier return created successfully", created));
    }

    /** Approves a Pending supplier return and deducts the returned stock. */
    @PutMapping("/supplier-returns/{returnId}/approve")
    public ResponseEntity<ApiResponse<SupplierReturnDetailsResponse>> approveSupplierReturn(
            @PathVariable Long returnId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        return ResponseEntity.ok(ApiResponse.ok(
                "Supplier return approved",
                supplierReturnService.approveSupplierReturn(returnId, actor)
        ));
    }

    /** Rejects a Pending supplier return. */
    @PutMapping("/supplier-returns/{returnId}/reject")
    public ResponseEntity<ApiResponse<SupplierReturnDetailsResponse>> rejectSupplierReturn(
            @PathVariable Long returnId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        return ResponseEntity.ok(ApiResponse.ok(
                "Supplier return rejected",
                supplierReturnService.rejectSupplierReturn(returnId, actor)
        ));
    }

    /** Archives a supplier return. */
    @PutMapping("/supplier-returns/{returnId}/archive")
    public ResponseEntity<ApiResponse<Void>> archiveSupplierReturn(
            @PathVariable Long returnId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        supplierReturnService.archiveSupplierReturn(returnId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Supplier return archived"));
    }

    /** Moves a supplier return to the trash. */
    @PutMapping("/supplier-returns/{returnId}/trash")
    public ResponseEntity<ApiResponse<Void>> moveSupplierReturnToTrash(
            @PathVariable Long returnId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        supplierReturnService.moveSupplierReturnToTrash(returnId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Supplier return moved to trash"));
    }

    // ── Customer Returns ────────────────────────────────────────────────────────

    /** Lists sales invoices that still have returnable lines. */
    @GetMapping("/customer-returns/invoices")
    public ResponseEntity<ApiResponse<List<ReturnableInvoiceOption>>> listReturnableInvoices() {
        return ResponseEntity.ok(ApiResponse.ok(customerReturnService.listReturnableInvoices()));
    }

    /** Returns the details of a single customer return. */
    @GetMapping("/customer-returns/{returnId}")
    public ResponseEntity<ApiResponse<CustomerReturnDetailsResponse>> getCustomerReturnDetails(
            @PathVariable Long returnId
    ) {
        return ResponseEntity.ok(
                ApiResponse.ok(customerReturnService.getCustomerReturnDetails(returnId))
        );
    }

    /** Creates a customer return against a sales invoice. */
    @PostMapping("/customer-returns")
    public ResponseEntity<ApiResponse<CustomerReturnDetailsResponse>> createCustomerReturn(
            @Valid @RequestBody CreateCustomerReturnRequest request,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        CustomerReturnDetailsResponse created = customerReturnService.createCustomerReturn(request, actor);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Customer return created successfully", created));
    }

    /** Approves a Pending customer return and applies its inventory effects. */
    @PutMapping("/customer-returns/{returnId}/approve")
    public ResponseEntity<ApiResponse<CustomerReturnDetailsResponse>> approveCustomerReturn(
            @PathVariable Long returnId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        return ResponseEntity.ok(ApiResponse.ok(
                "Customer return approved",
                customerReturnService.approveCustomerReturn(returnId, actor)
        ));
    }

    /** Rejects a Pending customer return. */
    @PutMapping("/customer-returns/{returnId}/reject")
    public ResponseEntity<ApiResponse<CustomerReturnDetailsResponse>> rejectCustomerReturn(
            @PathVariable Long returnId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        return ResponseEntity.ok(ApiResponse.ok(
                "Customer return rejected",
                customerReturnService.rejectCustomerReturn(returnId, actor)
        ));
    }

    /** Archives a customer return. */
    @PutMapping("/customer-returns/{returnId}/archive")
    public ResponseEntity<ApiResponse<Void>> archiveCustomerReturn(
            @PathVariable Long returnId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        customerReturnService.archiveCustomerReturn(returnId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Customer return archived"));
    }

    /** Moves a customer return to the trash. */
    @PutMapping("/customer-returns/{returnId}/trash")
    public ResponseEntity<ApiResponse<Void>> moveCustomerReturnToTrash(
            @PathVariable Long returnId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        customerReturnService.moveCustomerReturnToTrash(returnId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Customer return moved to trash"));
    }
}
