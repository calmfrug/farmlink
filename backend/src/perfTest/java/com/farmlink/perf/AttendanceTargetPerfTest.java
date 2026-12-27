package com.farmlink.perf;

import com.farmlink.support.MapperQuery;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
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
class AttendanceTargetPerfTest {

  private static final int WARM_UP = 20;
  private static final int RUNS = 100;

  @Autowired DataSource dataSource;
  @Autowired SqlSessionFactory sqlSessionFactory;

  private final StringBuilder out = new StringBuilder();

  @Test
  @DisplayName("자동 출근 측정: 자동 출근 대상과 출근 예정 알림 대상 조회의 결과, 읽은 행, 시간, 계획을 낸다")
  void measure() throws Exception {
    int posts = Integer.parseInt(System.getenv().getOrDefault("PERF_POSTS", "100000"));
    out.append("case\trows\tresult hash\trows read\tp50 ms\tp95 ms\n");
    try (Connection c = dataSource.getConnection()) {
      PerfData.seed(c, posts, PerfData.DEFAULT_DISPUTES);
      hideSomeRunningPosts(c);
      LocalDate lastWorkDate = PerfData.today(c).minusDays(3);
      measure(
          c,
          "findAutoAttendTargetIds",
          Map.of(
              "lastWorkDate",
              lastWorkDate,
              "disputableCheckedFrom",
              lastWorkDate.plusDays(1).atStartOfDay()));
      measure(c, "findAttendanceNoticeTargets", Map.of("lastWorkDate", lastWorkDate));
    }
    Path dir = Path.of(System.getenv().getOrDefault("PERF_OUT", "build/perf-attendance"));
    Files.createDirectories(dir);
    Files.writeString(dir.resolve("attendance-targets.txt"), out.toString());
  }

  private static void hideSomeRunningPosts(Connection c) throws SQLException {
    try (Statement s = c.createStatement()) {
      s.execute(
          "UPDATE job_post SET status = 'HIDDEN' WHERE title LIKE '진행 중 공고 %' AND id % 10 = 0");
      s.execute("ANALYZE TABLE job_post");
    }
  }

  private void measure(Connection c, String name, Map<String, Object> params) throws SQLException {
    MapperQuery query =
        MapperQuery.of(
            sqlSessionFactory, "com.farmlink.application.mapper.ApplicationMapper." + name, params);
    List<Map<String, Object>> rows = query.rows(c);
    long rowsRead = query.rowsRead(c);
    for (int i = 0; i < WARM_UP; i++) {
      query.rows(c);
    }
    long[] nanos = new long[RUNS];
    for (int i = 0; i < RUNS; i++) {
      long start = System.nanoTime();
      query.rows(c);
      nanos[i] = System.nanoTime() - start;
    }
    Arrays.sort(nanos);
    out.append(
        "%s\t%d\t%08x\t%d\t%.2f\t%.2f%n"
            .formatted(
                name,
                rows.size(),
                rows.toString().hashCode(),
                rowsRead,
                nanos[RUNS / 2] / 1e6,
                nanos[RUNS * 95 / 100] / 1e6));
    query.explain(c).forEach(row -> out.append("  ").append(row).append('\n'));
    query
        .mapSql(sql -> "EXPLAIN ANALYZE " + sql)
        .rows(c)
        .forEach(row -> out.append(row.values().iterator().next()).append('\n'));
  }
}
