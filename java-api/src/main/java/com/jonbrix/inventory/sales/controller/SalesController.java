package com.jonbrix.inventory.sales.controller;

import com.jonbrix.inventory.sales.dto.CashierShiftRowResponse;
import com.jonbrix.inventory.sales.dto.CashierShiftSummaryResponse;
import com.jonbrix.inventory.sales.dto.SaleDetailsResponse;
import com.jonbrix.inventory.sales.dto.SaleRowResponse;
import com.jonbrix.inventory.sales.dto.SalesPerformancePointResponse;
import com.jonbrix.inventory.sales.dto.SalesSummaryResponse;
import com.jonbrix.inventory.sales.service.SalesManagementService;
import com.jonbrix.inventory.shared.dto.ApiResponse;
import com.jonbrix.inventory.shared.dto.PagedResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/sales")
@RequiredArgsConstructor
public class SalesController {

    private final SalesManagementService salesManagementService;

    @GetMapping("/summary")
    public ResponseEntity<ApiResponse<SalesSummaryResponse>> getSummary() {
        return ResponseEntity.ok(ApiResponse.ok(salesManagementService.getSalesSummary()));
    }

    @GetMapping("/performance")
    public ResponseEntity<ApiResponse<List<SalesPerformancePointResponse>>> getPerformance(
            @RequestParam(defaultValue = "semiannual") String range
    ) {
        return ResponseEntity.ok(ApiResponse.ok(salesManagementService.getSalesPerformance(range)));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<PagedResponse<SaleRowResponse>>> listSales(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
            @RequestParam(required = false) String search
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                salesManagementService.listSales(page, size, status, fromDate, toDate, search)
        ));
    }

    @GetMapping("/{invoiceId}")
    public ResponseEntity<ApiResponse<SaleDetailsResponse>> getSaleDetails(
            @PathVariable Long invoiceId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(salesManagementService.getSaleDetails(invoiceId)));
    }

    @GetMapping("/shifts/summary")
    public ResponseEntity<ApiResponse<CashierShiftSummaryResponse>> getShiftSummary() {
        return ResponseEntity.ok(ApiResponse.ok(salesManagementService.getCashierShiftSummary()));
    }

    @GetMapping("/shifts")
    public ResponseEntity<ApiResponse<PagedResponse<CashierShiftRowResponse>>> listShifts(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                salesManagementService.listCashierShifts(page, size, status, fromDate, toDate)
        ));
    }
}
