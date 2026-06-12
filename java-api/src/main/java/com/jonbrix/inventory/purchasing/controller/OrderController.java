package com.jonbrix.inventory.purchasing.controller;

import com.jonbrix.inventory.purchasing.dto.CustomerReturnRowResponse;
import com.jonbrix.inventory.purchasing.dto.OrdersKpiResponse;
import com.jonbrix.inventory.purchasing.dto.PurchaseOrderRowResponse;
import com.jonbrix.inventory.purchasing.dto.SupplierReturnRowResponse;
import com.jonbrix.inventory.purchasing.service.OrderManagementService;
import com.jonbrix.inventory.shared.dto.ApiResponse;
import com.jonbrix.inventory.shared.dto.PagedResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

@RestController
@RequestMapping("/api/orders")
@RequiredArgsConstructor
public class OrderController {

    private final OrderManagementService orderManagementService;

    @GetMapping("/summary")
    public ResponseEntity<ApiResponse<OrdersKpiResponse>> getKpiSummary() {
        return ResponseEntity.ok(ApiResponse.ok(orderManagementService.getKpiSummary()));
    }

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
                ApiResponse.ok(orderManagementService.listSupplierReturns(
                        page, size, status, supplierId, fromDate, toDate, search
                ))
        );
    }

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
                ApiResponse.ok(orderManagementService.listCustomerReturns(
                        page, size, status, fromDate, toDate, search
                ))
        );
    }
}
