package com.jonbrix.inventory.purchasing.controller;

import com.jonbrix.inventory.purchasing.dto.CreatePurchaseOrderRequest;
import com.jonbrix.inventory.purchasing.dto.CustomerReturnRowResponse;
import com.jonbrix.inventory.purchasing.dto.OrdersKpiResponse;
import com.jonbrix.inventory.purchasing.dto.PurchaseOrderDetailsResponse;
import com.jonbrix.inventory.purchasing.dto.PurchaseOrderRowResponse;
import com.jonbrix.inventory.purchasing.dto.SupplierReturnRowResponse;
import com.jonbrix.inventory.purchasing.dto.VoidPurchaseOrderRequest;
import com.jonbrix.inventory.purchasing.service.OrderManagementService;
import com.jonbrix.inventory.purchasing.service.ReturnsQueryService;
import com.jonbrix.inventory.shared.dto.ApiResponse;
import com.jonbrix.inventory.shared.dto.PagedResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;

/**
 * REST endpoints for purchase orders and the related returns tabs: the KPI
 * summary, order listing/details/lifecycle, and supplier/customer return
 * listings. Order work is delegated to {@link OrderManagementService}; returns
 * browsing to {@link ReturnsQueryService}.
 */
@RestController
@RequestMapping("/api/orders")
@RequiredArgsConstructor
public class OrderController {

    private final OrderManagementService orderManagementService;
    private final ReturnsQueryService returnsQueryService;

    /** Returns the orders KPI summary. */
    @GetMapping("/summary")
    public ResponseEntity<ApiResponse<OrdersKpiResponse>> getKpiSummary() {
        return ResponseEntity.ok(ApiResponse.ok(orderManagementService.getKpiSummary()));
    }

    /** Lists purchase orders with pagination and optional filters. */
    @GetMapping
    public ResponseEntity<ApiResponse<PagedResponse<PurchaseOrderRowResponse>>> listPurchaseOrders(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Long supplierId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
            @RequestParam(required = false) String search
    ) {
        return ResponseEntity.ok(
                ApiResponse.ok(orderManagementService.listPurchaseOrders(
                        page, size, status, supplierId, fromDate, toDate, search
                ))
        );
    }

    /** Lists supplier returns with pagination and optional filters. */
    @GetMapping("/supplier-returns")
    public ResponseEntity<ApiResponse<PagedResponse<SupplierReturnRowResponse>>> listSupplierReturns(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Long supplierId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
            @RequestParam(required = false) String search
    ) {
        return ResponseEntity.ok(
                ApiResponse.ok(returnsQueryService.listSupplierReturns(
                        page, size, status, supplierId, fromDate, toDate, search
                ))
        );
    }

    /** Lists customer returns with pagination and optional filters. */
    @GetMapping("/customer-returns")
    public ResponseEntity<ApiResponse<PagedResponse<CustomerReturnRowResponse>>> listCustomerReturns(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
            @RequestParam(required = false) String search
    ) {
        return ResponseEntity.ok(
                ApiResponse.ok(returnsQueryService.listCustomerReturns(
                        page, size, status, fromDate, toDate, search
                ))
        );
    }

    /** Returns a purchase order's full details. */
    @GetMapping("/{orderId}")
    public ResponseEntity<ApiResponse<PurchaseOrderDetailsResponse>> getOrderDetails(
            @PathVariable Long orderId
    ) {
        return ResponseEntity.ok(
                ApiResponse.ok(orderManagementService.getPurchaseOrderDetails(orderId))
        );
    }

    /** Creates a new purchase order. */
    @PostMapping
    public ResponseEntity<ApiResponse<PurchaseOrderDetailsResponse>> createOrder(
            @Valid @RequestBody CreatePurchaseOrderRequest request,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        PurchaseOrderDetailsResponse created = orderManagementService.createPurchaseOrder(request, actor);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Purchase order created successfully", created));
    }

    /** Marks a purchase order as received, updating inventory stock. */
    @PutMapping("/{orderId}/receive")
    public ResponseEntity<ApiResponse<PurchaseOrderDetailsResponse>> receiveOrder(
            @PathVariable Long orderId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        PurchaseOrderDetailsResponse updated = orderManagementService.receivePurchaseOrder(orderId, actor);
        return ResponseEntity.ok(ApiResponse.ok("Order received and inventory updated", updated));
    }

    /** Voids a pending purchase order. */
    @PutMapping("/{orderId}/void")
    public ResponseEntity<ApiResponse<PurchaseOrderDetailsResponse>> voidOrder(
            @PathVariable Long orderId,
            @Valid @RequestBody VoidPurchaseOrderRequest request,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        PurchaseOrderDetailsResponse updated = orderManagementService.voidPurchaseOrder(orderId, request, actor);
        return ResponseEntity.ok(ApiResponse.ok("Purchase order voided", updated));
    }

    /** Moves a purchase order to the Archived state. */
    @PutMapping("/{orderId}/archive")
    public ResponseEntity<ApiResponse<Void>> archiveOrder(
            @PathVariable Long orderId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        orderManagementService.archivePurchaseOrder(orderId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Purchase order archived successfully"));
    }

    /** Moves a purchase order to Trash (soft delete). */
    @PutMapping("/{orderId}/trash")
    public ResponseEntity<ApiResponse<Void>> moveOrderToTrash(
            @PathVariable Long orderId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        orderManagementService.moveOrderToTrash(orderId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Purchase order moved to trash"));
    }
}
