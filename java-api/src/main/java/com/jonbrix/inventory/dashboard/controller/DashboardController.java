package com.jonbrix.inventory.dashboard.controller;

import com.jonbrix.inventory.dashboard.dto.DashboardOverviewResponse;
import com.jonbrix.inventory.dashboard.service.DashboardService;
import com.jonbrix.inventory.shared.dto.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoint for the dashboard landing page. Thin controller delegating all
 * aggregation to {@link DashboardService}.
 */
@RestController
@RequestMapping("/api/dashboard")
@RequiredArgsConstructor
public class DashboardController {

    private final DashboardService dashboardService;

    /** Returns the dashboard overview: sales KPIs, stock alerts, recent activity, and top sellers. */
    @GetMapping("/overview")
    public ResponseEntity<ApiResponse<DashboardOverviewResponse>> getOverview() {
        return ResponseEntity.ok(ApiResponse.ok(dashboardService.getOverview()));
    }
}
