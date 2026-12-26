package com.farmlink.admin.controller;

import com.farmlink.admin.dto.PendingCounts;
import com.farmlink.admin.dto.StatsRequest;
import com.farmlink.admin.dto.StatsRow;
import com.farmlink.admin.service.AdminStatsService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AdminStatsController {

  private final AdminStatsService adminStatsService;

  public AdminStatsController(AdminStatsService adminStatsService) {
    this.adminStatsService = adminStatsService;
  }

  @GetMapping("/api/admin/stats")
  List<StatsRow> stats(@Valid StatsRequest request) {
    return adminStatsService.getStats(request);
  }

  @GetMapping("/api/admin/pending-counts")
  PendingCounts pendingCounts() {
    return adminStatsService.getPendingCounts();
  }
}
