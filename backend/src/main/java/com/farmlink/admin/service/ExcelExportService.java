package com.farmlink.admin.service;

import com.farmlink.admin.dto.StatsRequest;
import com.farmlink.admin.dto.StatsRow;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.member.dto.AdminMemberSearchRequest;
import com.farmlink.member.dto.MemberAdminDetail;
import com.farmlink.member.service.MemberAdminService;
import com.farmlink.settlement.dto.SettlementItem;
import com.farmlink.settlement.service.SettlementService;
import java.io.IOException;
import java.io.OutputStream;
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
  private static final List<String> STATS_HEADER =
      List.of(
          "month",
          "regionCode",
          "regionName",
          "postedCount",
          "headcountSum",
          "acceptedCount",
          "matchRate",
          "applicationCount",
          "settlementAmount");

  private final MemberAdminService memberAdminService;
  private final SettlementService settlementService;
  private final AdminStatsService adminStatsService;

  public ExcelExportService(
      MemberAdminService memberAdminService,
      SettlementService settlementService,
      AdminStatsService adminStatsService) {
    this.memberAdminService = memberAdminService;
    this.settlementService = settlementService;
    this.adminStatsService = adminStatsService;
  }

  public void exportMembers(AdminMemberSearchRequest request, OutputStream out) throws IOException {
    List<MemberAdminDetail> members =
        withinLimit(memberAdminService.searchAll(request, MAX_ROWS + 1));
    write(out, "members", MEMBER_HEADER, members.stream().map(ExcelExportService::cells).toList());
  }

  public void exportSettlements(LocalDate from, LocalDate to, OutputStream out) throws IOException {
    List<SettlementItem> settlements =
        withinLimit(settlementService.listCreatedBetween(from, to, MAX_ROWS + 1));
    write(
        out,
        "settlements",
        SETTLEMENT_HEADER,
        settlements.stream().map(ExcelExportService::cells).toList());
  }

  public void exportStats(StatsRequest request, OutputStream out) throws IOException {
    List<StatsRow> stats = withinLimit(adminStatsService.getStats(request));
    write(out, "stats", STATS_HEADER, stats.stream().map(ExcelExportService::cells).toList());
  }

  private static <T> List<T> withinLimit(List<T> rows) {
    if (rows.size() > MAX_ROWS) {
      throw new BusinessException(ErrorCode.TOO_MANY_ROWS);
    }
    return rows;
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

  private static List<Object> cells(StatsRow s) {
    return Arrays.asList(
        s.month(),
        s.regionCode(),
        s.regionName(),
        s.postedCount(),
        s.headcountSum(),
        s.acceptedCount(),
        s.matchRate(),
        s.applicationCount(),
        s.settlementAmount());
  }

  private static void write(
      OutputStream out, String sheetName, List<String> header, List<List<Object>> rows)
      throws IOException {
    try (SXSSFWorkbook workbook = new SXSSFWorkbook()) {
      Sheet sheet = workbook.createSheet(sheetName);
      writeRow(sheet.createRow(0), List.copyOf(header));
      for (int i = 0; i < rows.size(); i++) {
        writeRow(sheet.createRow(i + 1), rows.get(i));
      }
      workbook.write(out);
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
