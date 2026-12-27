package com.farmlink.perf;

import com.farmlink.common.dto.PageRequest;
import com.farmlink.report.dto.ReportSearchRequest;
import com.farmlink.report.service.ReportService;
import com.farmlink.support.MemberFixture;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

@SpringBootTest
@ActiveProfiles("test")
@TestPropertySource(
    properties = {
      "ADMIN_EMAIL=",
      "ADMIN_PASSWORD=",
      "spring.datasource.url=${PERF_JDBC_URL:}",
      "spring.datasource.username=root",
      "spring.datasource.password=root",
      "farmlink.upload-dir=build/perf-uploads"
    })
class ReportListPerfTest {

  private static final int REPORTS = 1000;
  private static final int WARM_UP = 300;
  private static final int RUNS = 500;

  @Autowired JdbcTemplate jdbc;
  @Autowired ReportService service;

  private final StringBuilder out = new StringBuilder();

  @Test
  @DisplayName("신고 목록 측정: 내 신고, 관리자 신고, 상세의 지난 신고를 20건과 100건으로 읽는다")
  void measure() throws Exception {
    long reporterId = MemberFixture.insertCounterpart(jdbc, "report-perf@farm.com");
    MemberFixture.insertMany(jdbc, "report-target", REPORTS, "ACTIVE");
    jdbc.update(
        "INSERT INTO report (reporter_id, target_id, reason_type, content, created_at)"
            + " SELECT ?, id, ELT(1 + MOD(id, 3), 'NO_SHOW', 'ABUSE', 'ETC'), '측정용 신고',"
            + " '2031-03-01 09:00:00' + INTERVAL id SECOND"
            + " FROM member WHERE email LIKE 'report-target%' ORDER BY id",
        reporterId);
    jdbc.execute("ANALYZE TABLE report, member");
    ReportSearchRequest all = new ReportSearchRequest(null, null, null, null);
    Map<String, Supplier<Object>> cases = new LinkedHashMap<>();
    for (int size : new int[] {20, 100}) {
      PageRequest page = new PageRequest(0, size);
      cases.put("mine " + size, () -> service.listMine(reporterId, page));
      cases.put("admin " + size, () -> service.search(all, page));
    }
    for (int size : new int[] {20, 100}) {
      long reportId = seedPastReports(size);
      cases.put("detail " + size, () -> service.get(reportId));
    }
    for (int i = 0; i < WARM_UP; i++) {
      cases.values().forEach(Supplier::get);
    }
    out.append("case\tselects\tp50 ms\tp95 ms\tresult hash\n");
    cases.forEach(this::measure);
    Path dir = Path.of(System.getenv().getOrDefault("PERF_OUT", "build/perf-report"));
    Files.createDirectories(dir);
    Files.writeString(dir.resolve("report-list.tsv"), out.toString());
  }

  private long seedPastReports(int size) {
    long reporterId = MemberFixture.insertCounterpart(jdbc, "report-pair-a" + size + "@farm.com");
    long targetId = MemberFixture.insertCounterpart(jdbc, "report-pair-b" + size + "@farm.com");
    jdbc.update(
        "INSERT INTO report (reporter_id, target_id, reason_type, content, status, created_at)"
            + " SELECT ?, ?, ELT(1 + MOD(id, 3), 'NO_SHOW', 'ABUSE', 'ETC'), '측정용 신고',"
            + " 'DISMISSED', '2031-04-01 09:00:00' + INTERVAL id SECOND"
            + " FROM member WHERE email LIKE 'report-target%' ORDER BY id LIMIT ?",
        reporterId, targetId, size + 1);
    return jdbc.queryForObject(
        "SELECT MAX(id) FROM report WHERE reporter_id = ?", Long.class, reporterId);
  }

  private void measure(String name, Supplier<Object> read) {
    long before = selects();
    Object result = read.get();
    long selects = selects() - before;
    long[] nanos = new long[RUNS];
    for (int i = 0; i < RUNS; i++) {
      long start = System.nanoTime();
      read.get();
      nanos[i] = System.nanoTime() - start;
    }
    Arrays.sort(nanos);
    out.append(
        "%s\t%d\t%.2f\t%.2f\t%08x%n"
            .formatted(
                name,
                selects,
                nanos[RUNS / 2] / 1e6,
                nanos[RUNS * 95 / 100] / 1e6,
                result.toString().hashCode()));
  }

  private long selects() {
    return jdbc.queryForObject(
        "SHOW GLOBAL STATUS LIKE 'Com_select'", (rs, rowNum) -> rs.getLong("Value"));
  }
}
