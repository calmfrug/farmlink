package com.farmlink.perf;

import com.farmlink.common.privacy.PersonalDataMasker;
import com.farmlink.job.dto.JobSearchLocation;
import com.farmlink.support.MapperQuery;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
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
class DateCountPerfTest {

  private static final int TIMING_RUNS = 5;
  private static final int WINDOW_DAYS = 41;

  @Autowired DataSource dataSource;
  @Autowired SqlSessionFactory sqlSessionFactory;

  @Test
  @DisplayName("날짜별 공고 수 측정: 조건마다 여섯 주의 수를 세는 시간과 읽은 행을 낸다")
  void measureDateCounts() throws Exception {
    int posts = Integer.parseInt(System.getenv().getOrDefault("PERF_POSTS", "166667"));
    int workDays = Integer.parseInt(System.getenv().getOrDefault("PERF_WORK_DAYS", "0"));
    StringBuilder out = new StringBuilder("query\trows\tms\tdays\ttotal\n");
    StringBuilder plans = new StringBuilder();
    try (Connection c = dataSource.getConnection()) {
      PerfData.seedPosts(c, posts, 1);
      seedEveryWorkDate(c, workDays);
      LocalDate today = PerfData.today(c);
      for (Map.Entry<String, Map<String, Object>> filter : filters().entrySet()) {
        Map<String, Object> params = new HashMap<>(filter.getValue());
        params.put("today", today);
        params.put("scanMax", 20_000);
        params.put("dateFrom", today);
        params.put("dateTo", today.plusDays(WINDOW_DAYS));
        MapperQuery query =
            MapperQuery.of(
                sqlSessionFactory, "com.farmlink.job.mapper.JobMapper.countByDate", params);
        long rows = query.rowsRead(c);
        List<Map<String, Object>> found = query.rows(c);
        long total = found.stream().mapToLong(row -> ((Number) row.get("count")).longValue()).sum();
        out.append(
            "%s\t%d\t%.1f\t%d\t%d%n"
                .formatted(filter.getKey(), rows, medianMillis(c, query), found.size(), total));
        plans.append(filter.getKey()).append('\n');
        query
            .mapSql(sql -> "EXPLAIN ANALYZE " + sql)
            .rows(c)
            .forEach(row -> plans.append(row.values()).append('\n'));
      }
    }
    Path dir = Path.of(System.getenv().getOrDefault("PERF_OUT", "build/perf-date-counts"));
    String name = "date-counts-" + posts + (workDays > 0 ? "-" + workDays + "days" : "");
    Files.createDirectories(dir);
    Files.writeString(dir.resolve(name + ".tsv"), out.toString());
    Files.writeString(dir.resolve(name + "-plans.txt"), plans.toString());
  }

  private static void seedEveryWorkDate(Connection c, int workDays) throws SQLException {
    try (Statement s = c.createStatement()) {
      if (workDays > 0) {
        s.execute(
            "UPDATE job_post SET last_work_date = first_work_date + INTERVAL "
                + (workDays - 1)
                + " DAY");
      }
      s.execute(
          "INSERT IGNORE INTO job_post_date (job_post_id, work_date)"
              + " WITH RECURSIVE seq (n) AS (SELECT 1 UNION ALL SELECT n + 1 FROM seq WHERE n < 13)"
              + " SELECT id, first_work_date + INTERVAL n DAY FROM job_post JOIN seq"
              + " ON first_work_date + INTERVAL n DAY <= last_work_date");
      s.execute("ANALYZE TABLE job_post, job_post_date");
    }
  }

  private static Map<String, Map<String, Object>> filters() {
    Map<String, Map<String, Object>> filters = new LinkedHashMap<>();
    filters.put("none", Map.of());
    filters.put("none, viewer", Map.of("viewerId", 1L));
    filters.put("region", Map.of("regionCodes", List.of("47")));
    filters.put("hourly", Map.of("wageType", "HOURLY"));
    filters.put("10km", Map.of("viewerId", 1L, "location", JobSearchLocation.of(37.5, 127.0, 10)));
    filters.put("50km", Map.of("viewerId", 1L, "location", JobSearchLocation.of(37.5, 127.0, 50)));
    filters.put("common word", Map.of("viewerId", 1L, "keyword", "일손", "searchType", "all"));
    filters.put("no match word", Map.of("viewerId", 1L, "keyword", "없는낱말", "searchType", "all"));
    filters.put("common word, anonymous", anonymousKeyword("일손"));
    filters.put("no match word, anonymous", anonymousKeyword("없는낱말"));
    return filters;
  }

  private static Map<String, Object> anonymousKeyword(String keyword) {
    return Map.of(
        "keyword",
        keyword,
        "searchType",
        "all",
        "hiddenNumber",
        PersonalDataMasker.HIDDEN_NUMBER_IN_SQL);
  }

  private static double medianMillis(Connection c, MapperQuery query) throws SQLException {
    List<Double> millis = new ArrayList<>();
    for (int i = 0; i < TIMING_RUNS; i++) {
      long start = System.nanoTime();
      query.rows(c);
      millis.add((System.nanoTime() - start) / 1_000_000.0);
    }
    millis.sort(null);
    return millis.get(TIMING_RUNS / 2);
  }
}
