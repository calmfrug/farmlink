package com.farmlink.admin.service;

import com.farmlink.admin.domain.AccessAction;
import com.farmlink.admin.dto.StatsRequest;
import com.farmlink.admin.dto.StatsRow;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.common.privacy.PersonalDataMasker;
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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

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
          "createdAt",
          "hourlyWage",
          "workMinutes");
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
  private final AdminAccessLogService accessLogService;
  private final TransactionTemplate transaction;

  public ExcelExportService(
      MemberAdminService memberAdminService,
      SettlementService settlementService,
      AdminStatsService adminStatsService,
      AdminAccessLogService accessLogService,
      TransactionTemplate transaction) {
    this.memberAdminService = memberAdminService;
    this.settlementService = settlementService;
    this.adminStatsService = adminStatsService;
    this.accessLogService = accessLogService;
    this.transaction = transaction;
  }

  public void exportMembers(AdminMemberSearchRequest request, Long adminId, OutputStream out)
      throws IOException {
    List<MemberAdminDetail> members =
        transaction.execute(status -> {
          List<MemberAdminDetail> found =
              withinLimit(memberAdminService.searchAll(request, MAX_ROWS + 1));
          accessLogService.record(
              adminId, AccessAction.MEMBER_EXCEL, null, memberSummary(request, found.size()));
          return found;
        });
    write(out, "members", MEMBER_HEADER, members.stream().map(ExcelExportService::cells).toList());
  }

  public void exportSettlements(LocalDate from, LocalDate to, Long adminId, OutputStream out)
      throws IOException {
    List<SettlementItem> settlements =
        transaction.execute(status -> {
          List<SettlementItem> found =
              withinLimit(settlementService.listCreatedBetween(from, to, MAX_ROWS + 1));
          accessLogService.record(
              adminId,
              AccessAction.SETTLEMENT_EXCEL,
              null,
              settlementSummary(from, to, found.size()));
          return found;
        });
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
        PersonalDataMasker.maskEmail(m.email()),
        PersonalDataMasker.maskName(m.name()),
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
        PersonalDataMasker.maskName(s.poster().name()),
        s.worker().id(),
        PersonalDataMasker.maskName(s.worker().name()),
        s.dailyWage(),
        s.workDays(),
        s.amount(),
        s.status(),
        s.paidAt(),
        s.createdAt(),
        s.hourlyWage(),
        s.workMinutes());
  }

  private static String memberSummary(AdminMemberSearchRequest request, int rowCount) {
    List<String> conditions = new ArrayList<>();
    String keyword = request.keyword() == null ? "" : request.keyword().strip();
    if (!keyword.isEmpty()) {
      conditions.add("검색어 있음");
    }
    if (request.status() != null) {
      conditions.add("상태 " + request.status());
    }
    if (request.gradeCode() != null) {
      conditions.add("등급 조건 있음");
    }
    if (request.memberType() != null) {
      conditions.add("회원 유형 " + request.memberType());
    }
    if (request.resetRequested() != null) {
      conditions.add(request.resetRequested() ? "재설정 요청 있음" : "재설정 요청 없음");
    }
    if (conditions.isEmpty()) {
      return "조건 없음, " + rowCount + "행";
    }
    return String.join(", ", conditions) + ", " + rowCount + "행";
  }

  private static String settlementSummary(LocalDate from, LocalDate to, int rowCount) {
    return "기간 " + from + "~" + to + ", " + rowCount + "행";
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
