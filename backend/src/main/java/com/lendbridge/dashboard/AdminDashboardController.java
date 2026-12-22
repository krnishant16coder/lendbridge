package com.lendbridge.dashboard;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin")
@Tag(name = "Admin - Dashboard", description = "Administrative overview of both independent ledgers (ADMIN only)")
public class AdminDashboardController {

    private final DashboardService dashboardService;

    public AdminDashboardController(DashboardService dashboardService) {
        this.dashboardService = dashboardService;
    }

    @GetMapping("/dashboard")
    @Operation(summary = "Admin dashboard: user stats, provider-ledger and recipient-ledger totals, monthly flows, upcoming dues and recent activity")
    public DashboardDtos.AdminDashboardResponse dashboard() {
        return dashboardService.adminDashboard();
    }
}
