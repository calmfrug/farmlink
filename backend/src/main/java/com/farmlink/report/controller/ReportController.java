package com.farmlink.report.controller;

import com.farmlink.common.dto.PageRequest;
import com.farmlink.common.dto.PageResponse;
import com.farmlink.common.security.LoginMember;
import com.farmlink.report.dto.ReportCreateRequest;
import com.farmlink.report.dto.ReportItem;
import com.farmlink.report.service.ReportService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ReportController {

  private final ReportService reportService;

  public ReportController(ReportService reportService) {
    this.reportService = reportService;
  }

  @PostMapping("/api/reports")
  @ResponseStatus(HttpStatus.CREATED)
  ReportItem create(
      @AuthenticationPrincipal LoginMember login, @Valid @RequestBody ReportCreateRequest request) {
    return reportService.create(login.id(), request);
  }

  @GetMapping("/api/reports/mine")
  PageResponse<ReportItem> listMine(
      @AuthenticationPrincipal LoginMember login, @Valid PageRequest page) {
    return reportService.listMine(login.id(), page);
  }
}
