package com.jonbrix.inventory.sales.controller;

import com.jonbrix.inventory.sales.dto.CashierShiftRowResponse;
import com.jonbrix.inventory.sales.dto.CashierShiftSummaryResponse;
import com.jonbrix.inventory.sales.dto.SaleDetailsResponse;
import com.jonbrix.inventory.sales.dto.SaleRowResponse;
import com.jonbrix.inventory.sales.dto.SalesPerformancePointResponse;
import com.jonbrix.inventory.sales.dto.SalesSummaryResponse;
import com.jonbrix.inventory.sales.service.CashierShiftQueryService;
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

/**
 * REST endpoints for sales reporting: KPI summary, performance series, the sales
 * listing/details, and cashier-shift reporting. Sales work is delegated to
 * {@link SalesManagementService}; shift reporting to {@link CashierShiftQueryService}.
 */
@RestController
@RequestMapping("/api/sales")
@RequiredArgsConstructor
public class SalesController {

    private final SalesManagementService salesManagementService;
    private final CashierShiftQueryService cashierShiftQueryService;

    /** Returns the sales KPI summary. */
    @GetMapping("/summary")
    public ResponseEntity<ApiResponse<SalesSummaryResponse>> getSummary() {
        return ResponseEntity.ok(ApiResponse.ok(salesManagementService.getSalesSummary()));
    }

    /** Returns the revenue/transaction series for the given range. */
    @GetMapping("/performance")
    public ResponseEntity<ApiResponse<List<SalesPerformancePointResponse>>> getPerformance(
            @RequestParam(defaultValue = "semiannual") String range
    ) {
        return ResponseEntity.ok(ApiResponse.ok(salesManagementService.getSalesPerformance(range)));
    }

    /** Lists sales with pagination and optional filters. */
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

    /** Returns the details of a single sales invoice. */
    @GetMapping("/{invoiceId}")
    public ResponseEntity<ApiResponse<SaleDetailsResponse>> getSaleDetails(
            @PathVariable Long invoiceId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(salesManagementService.getSaleDetails(invoiceId)));
    }

    /** Returns the cashier-shift drawer totals summary. */
    @GetMapping("/shifts/summary")
    public ResponseEntity<ApiResponse<CashierShiftSummaryResponse>> getShiftSummary() {
        return ResponseEntity.ok(ApiResponse.ok(cashierShiftQueryService.getCashierShiftSummary()));
    }

    /** Lists cashier shifts with pagination and optional filters. */
    @GetMapping("/shifts")
    public ResponseEntity<ApiResponse<PagedResponse<CashierShiftRowResponse>>> listShifts(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                cashierShiftQueryService.listCashierShifts(page, size, status, fromDate, toDate)
        ));
    }
}
