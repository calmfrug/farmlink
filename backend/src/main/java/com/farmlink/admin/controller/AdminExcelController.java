package com.farmlink.admin.controller;

import com.farmlink.admin.dto.SettlementExcelRequest;
import com.farmlink.admin.dto.StatsRequest;
import com.farmlink.admin.service.ExcelExportService;
import com.farmlink.common.dto.PageRequest;
import com.farmlink.common.security.LoginMember;
import com.farmlink.member.dto.AdminMemberSearchRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AdminExcelController {

  private static final String XLSX =
      "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

  private final ExcelExportService service;
  private final Clock clock;

  public AdminExcelController(ExcelExportService service, Clock clock) {
    this.service = service;
    this.clock = clock;
  }

  @GetMapping("/api/admin/members/excel")
  void members(
      @Valid AdminMemberSearchRequest request,
      @Valid PageRequest page,
      @AuthenticationPrincipal LoginMember login,
      HttpServletResponse response)
      throws IOException {
    ByteArrayOutputStream buffer = new ByteArrayOutputStream();
    service.exportMembers(request, login.id(), buffer);
    send(response, "members", buffer);
  }

  @GetMapping("/api/admin/settlements/excel")
  void settlements(
      @Valid SettlementExcelRequest request,
      @AuthenticationPrincipal LoginMember login,
      HttpServletResponse response)
      throws IOException {
    ByteArrayOutputStream buffer = new ByteArrayOutputStream();
    service.exportSettlements(request.from(), request.to(), login.id(), buffer);
    send(response, "settlements", buffer);
  }

  @GetMapping("/api/admin/stats/excel")
  void stats(@Valid StatsRequest request, HttpServletResponse response) throws IOException {
    ByteArrayOutputStream buffer = new ByteArrayOutputStream();
    service.exportStats(request, buffer);
    send(response, "stats", buffer);
  }

  private void send(HttpServletResponse response, String kind, ByteArrayOutputStream buffer)
      throws IOException {
    String today = LocalDate.now(clock).format(DateTimeFormatter.BASIC_ISO_DATE);
    response.setContentType(XLSX);
    response.setHeader(
        HttpHeaders.CONTENT_DISPOSITION,
        ContentDisposition.attachment()
            .filename("farmlink-" + kind + "-" + today + ".xlsx")
            .build()
            .toString());
    buffer.writeTo(response.getOutputStream());
  }
}
