package com.farmlink.application.controller;

import com.farmlink.application.domain.DisputeStatus;
import com.farmlink.application.dto.AttendanceDisputeAdminDetail;
import com.farmlink.application.dto.AttendanceDisputeItem;
import com.farmlink.application.dto.DisputeResolveRequest;
import com.farmlink.application.service.ApplicationService;
import com.farmlink.common.dto.PageRequest;
import com.farmlink.common.dto.PageResponse;
import com.farmlink.common.security.LoginMember;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/attendance-disputes")
public class AttendanceDisputeAdminController {

  private final ApplicationService applicationService;

  public AttendanceDisputeAdminController(ApplicationService applicationService) {
    this.applicationService = applicationService;
  }

  @GetMapping
  PageResponse<AttendanceDisputeItem> list(
      @RequestParam(required = false) DisputeStatus status, @Valid PageRequest page) {
    return applicationService.listDisputes(status, page);
  }

  @GetMapping("/{id:\\d+}")
  AttendanceDisputeAdminDetail get(@PathVariable Long id) {
    return applicationService.getDispute(id);
  }

  @PostMapping("/{id:\\d+}/accept")
  AttendanceDisputeAdminDetail accept(
      @PathVariable Long id,
      @Valid @RequestBody DisputeResolveRequest request,
      @AuthenticationPrincipal LoginMember login) {
    return applicationService.resolveDispute(id, login.id(), true, request.comment());
  }

  @PostMapping("/{id:\\d+}/dismiss")
  AttendanceDisputeAdminDetail dismiss(
      @PathVariable Long id,
      @Valid @RequestBody DisputeResolveRequest request,
      @AuthenticationPrincipal LoginMember login) {
    return applicationService.resolveDispute(id, login.id(), false, request.comment());
  }
}
