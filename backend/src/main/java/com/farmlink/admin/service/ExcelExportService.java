package com.farmlink.admin.service;

import com.farmlink.common.dto.PageRequest;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.member.dto.AdminMemberSearchRequest;
import com.farmlink.member.dto.MemberAdminDetail;
import com.farmlink.member.service.MemberAdminService;
import com.farmlink.settlement.dto.SettlementItem;
import com.farmlink.settlement.service.SettlementService;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.List;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.springframework.stereotype.Service;

@Service
public class ExcelExportService {

  public static final int MAX_ROWS = 10_000;

  private static final List<String> MEMBER_HEADER =
      List.of("id", "email", "name", "role", "status", "grade", "region", "createdAt");
  private static final List<String> SETTLEMENT_HEADER =
      List.of(
          "id",
          "applicationId",
          "jobTitle",
          "posterId",
          "posterName",
          "workerId",
          "workerName",
          "dailyWage",
          "workDays",
          "amount",
          "status",
          "paidAt",
          "createdAt");

  private final MemberAdminService memberAdminService;
  private final SettlementService settlementService;

  public ExcelExportService(
      MemberAdminService memberAdminService, SettlementService settlementService) {
    this.memberAdminService = memberAdminService;
    this.settlementService = settlementService;
  }

  public void exportMembers(AdminMemberSearchRequest request, OutputStream out) {
    requireWithinLimit(memberAdminService.count(request));
    List<MemberAdminDetail> members =
        memberAdminService.search(request, new PageRequest(0, MAX_ROWS)).content();
    write(out, "members", MEMBER_HEADER, members.stream().map(ExcelExportService::cells).toList());
  }

  public void exportSettlements(LocalDate from, LocalDate to, OutputStream out) {
    requireWithinLimit(settlementService.countCreatedBetween(from, to));
    List<SettlementItem> settlements = settlementService.listCreatedBetween(from, to, MAX_ROWS);
    write(
        out,
        "settlements",
        SETTLEMENT_HEADER,
        settlements.stream().map(ExcelExportService::cells).toList());
  }

  private static void requireWithinLimit(long count) {
    if (count > MAX_ROWS) {
      throw new BusinessException(ErrorCode.TOO_MANY_ROWS);
    }
  }

  private static List<Object> cells(MemberAdminDetail m) {
    return Arrays.asList(
        m.id(),
        m.email(),
        m.name(),
        m.memberType(),
        m.status(),
        m.gradeName(),
        m.regionName(),
        m.createdAt());
  }

  private static List<Object> cells(SettlementItem s) {
    return Arrays.asList(
        s.id(),
        s.applicationId(),
        s.jobTitle(),
        s.poster().id(),
        s.poster().name(),
        s.worker().id(),
        s.worker().name(),
        s.dailyWage(),
        s.workDays(),
        s.amount(),
        s.status(),
        s.paidAt(),
        s.createdAt());
  }

  private static void write(
      OutputStream out, String sheetName, List<String> header, List<List<Object>> rows) {
    try (SXSSFWorkbook workbook = new SXSSFWorkbook()) {
      Sheet sheet = workbook.createSheet(sheetName);
      writeRow(sheet.createRow(0), List.copyOf(header));
      for (int i = 0; i < rows.size(); i++) {
        writeRow(sheet.createRow(i + 1), rows.get(i));
      }
      workbook.write(out);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static void writeRow(Row row, List<?> values) {
    for (int col = 0; col < values.size(); col++) {
      switch (values.get(col)) {
        case null -> {}
        case Number n -> row.createCell(col).setCellValue(n.doubleValue());
        case OffsetDateTime t ->
            row.createCell(col).setCellValue(DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(t));
        case Object o -> row.createCell(col).setCellValue(o.toString());
      }
    }
  }
}
