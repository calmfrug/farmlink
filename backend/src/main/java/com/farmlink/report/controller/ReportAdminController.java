package com.farmlink.report.controller;

import com.farmlink.common.dto.PageRequest;
import com.farmlink.common.dto.PageResponse;
import com.farmlink.common.security.LoginMember;
import com.farmlink.report.dto.ProcessRequest;
import com.farmlink.report.dto.ReportAdminDetail;
import com.farmlink.report.dto.ReportItem;
import com.farmlink.report.dto.ReportSearchRequest;
import com.farmlink.report.service.ReportService;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ReportAdminController {

  private final ReportService reportService;

  public ReportAdminController(ReportService reportService) {
    this.reportService = reportService;
  }

  @GetMapping("/api/admin/reports")
  PageResponse<ReportItem> search(@Valid ReportSearchRequest request, @Valid PageRequest page) {
    return reportService.search(request, page);
  }

  @GetMapping("/api/admin/reports/{id}")
  ReportAdminDetail get(@PathVariable Long id) {
    return reportService.get(id);
  }

  @PostMapping("/api/admin/reports/{id}/accept")
  ReportAdminDetail accept(
      @PathVariable Long id,
      @Valid @RequestBody ProcessRequest request,
      @AuthenticationPrincipal LoginMember login) {
    return reportService.accept(id, request, login.id());
  }

  @PostMapping("/api/admin/reports/{id}/dismiss")
  ReportAdminDetail dismiss(
      @PathVariable Long id,
      @Valid @RequestBody ProcessRequest request,
      @AuthenticationPrincipal LoginMember login) {
    return reportService.dismiss(id, request, login.id());
  }
}
