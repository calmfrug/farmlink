package com.farmlink.batch.controller;

import com.farmlink.batch.dto.BatchExecutionItem;
import com.farmlink.batch.dto.BatchFailedDates;
import com.farmlink.batch.dto.BatchRunRequest;
import com.farmlink.batch.service.DailyBatchLauncher;
import com.farmlink.common.dto.PageRequest;
import com.farmlink.common.dto.PageResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class BatchAdminController {

  private final DailyBatchLauncher launcher;

  public BatchAdminController(DailyBatchLauncher launcher) {
    this.launcher = launcher;
  }

  @PostMapping("/api/admin/batch/daily")
  BatchExecutionItem runDaily(@Valid @RequestBody BatchRunRequest request) {
    return launcher.run(request.targetDate());
  }

  @GetMapping("/api/admin/batch/executions")
  PageResponse<BatchExecutionItem> executions(@Valid PageRequest page) {
    return launcher.listExecutions(page);
  }

  @GetMapping("/api/admin/batch/failed-dates")
  BatchFailedDates failedDates() {
    return launcher.failedDates();
  }
}
