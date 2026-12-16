package com.farmlink.notification.controller;

import com.farmlink.common.dto.PageRequest;
import com.farmlink.common.dto.PageResponse;
import com.farmlink.notification.domain.OutboxStatus;
import com.farmlink.notification.dto.OutboxItem;
import com.farmlink.notification.dto.OutboxSummary;
import com.farmlink.notification.service.PushOutboxAdminService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class PushOutboxAdminController {

  private final PushOutboxAdminService outboxAdminService;

  public PushOutboxAdminController(PushOutboxAdminService outboxAdminService) {
    this.outboxAdminService = outboxAdminService;
  }

  @GetMapping("/api/admin/push-outbox/summary")
  OutboxSummary summary() {
    return outboxAdminService.summary();
  }

  @GetMapping("/api/admin/push-outbox")
  PageResponse<OutboxItem> list(
      @RequestParam(required = false) OutboxStatus status, @Valid PageRequest page) {
    return outboxAdminService.list(status, page);
  }

  @PostMapping("/api/admin/push-outbox/{id:\\d+}/retry")
  OutboxItem retry(@PathVariable Long id) {
    return outboxAdminService.retry(id);
  }
}
