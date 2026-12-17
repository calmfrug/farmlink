package com.farmlink.admin.controller;

import com.farmlink.admin.dto.AccessLogItem;
import com.farmlink.admin.dto.AccessLogSearchRequest;
import com.farmlink.admin.service.AdminAccessLogService;
import com.farmlink.common.dto.PageRequest;
import com.farmlink.common.dto.PageResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AdminAccessLogController {

  private final AdminAccessLogService service;

  public AdminAccessLogController(AdminAccessLogService service) {
    this.service = service;
  }

  @GetMapping("/api/admin/access-logs")
  PageResponse<AccessLogItem> list(@Valid AccessLogSearchRequest request, @Valid PageRequest page) {
    return service.list(request, page);
  }
}
