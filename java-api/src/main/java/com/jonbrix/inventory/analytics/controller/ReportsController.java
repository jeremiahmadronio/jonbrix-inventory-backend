package com.jonbrix.inventory.analytics.controller;

import com.jonbrix.inventory.analytics.dto.ReportsOverviewResponse;
import com.jonbrix.inventory.analytics.service.ReportsService;
import com.jonbrix.inventory.shared.dto.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

/**
 * REST endpoint under {@code /api/reports} that serves the aggregated dashboard
 * overview (sales, inventory, supplier, and cashier-shift sections) for a date range.
 */
@RestController
@RequestMapping("/api/reports")
@RequiredArgsConstructor
public class ReportsController {

    private final ReportsService reportsService;

    /**
     * Builds the reports overview for the given date range.
     *
     * @param fromDate inclusive start date; {@code null} defaults to the service's range
     * @param toDate   inclusive end date; {@code null} defaults to the service's range
     * @return the aggregated overview response
     */
    @GetMapping("/overview")
    public ResponseEntity<ApiResponse<ReportsOverviewResponse>> getOverview(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate
    ) {
        return ResponseEntity.ok(ApiResponse.ok(reportsService.getOverview(fromDate, toDate)));
    }
}
