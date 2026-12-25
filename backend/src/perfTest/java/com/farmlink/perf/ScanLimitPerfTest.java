package com.farmlink.perf;

import com.farmlink.job.domain.JobCursor;
import com.farmlink.job.domain.JobScanEndRow;
import com.farmlink.job.domain.JobSort;
import com.farmlink.job.dto.JobSearchLocation;
import com.farmlink.seeker.domain.SeekerPostCursor;
import com.farmlink.support.MapperQuery;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.LocalDateTime;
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
class ScanLimitPerfTest {

  private static final int TIMING_RUNS = 7;
  private static final int PAGE_ROWS = 21;
  private static final int SCAN_OFFSET = 19_999;
  private static final int SEEKERS = 100_000;
  private static final String JOB = "com.farmlink.job.mapper.JobMapper.";
  private static final String SEEKER = "com.farmlink.seeker.mapper.SeekerPostMapper.";

  @Autowired DataSource dataSource;
  @Autowired SqlSessionFactory sqlSessionFactory;

  private final StringBuilder out = new StringBuilder();
  private LocalDate today;

  private record Cost(long rows, double millis, int found) {}

  @Test
  @DisplayName("살피는 범위의 상한 측정: 공고 필터 검색과 구직 글 검색의 첫 쪽을 상한 없이, 상한을 두고, 힌트를 빼고 잰다")
  void measureScanLimit() throws Exception {
    int posts = Integer.parseInt(System.getenv().getOrDefault("PERF_POSTS", "166667"));
    try (Connection c = dataSource.getConnection()) {
      PerfData.seedPosts(c, posts, PerfData.DEFAULT_WORKERS);
      today = PerfData.today(c);
      out.append("query\tvariant\trows\tms\tfound\n");
      for (Map.Entry<String, Map<String, Object>> filter : jobFilters().entrySet()) {
        for (JobSort sort : List.of(JobSort.latest, JobSort.wageDesc, JobSort.workDateAsc)) {
          measureJob(c, filter.getKey(), sort, filter.getValue());
        }
      }
      seedSeekers(c);
      measureSeekers(c, "expired 0%");
      execute(
          c,
          "UPDATE seeker_post SET first_available_date = CURDATE() - INTERVAL 2 DAY,"
              + " last_available_date = CURDATE() - INTERVAL 1 DAY WHERE id % 10 < 8");
      execute(c, "ANALYZE TABLE seeker_post");
      measureSeekers(c, "expired 80%");
    }
    Path dir = Path.of(System.getenv().getOrDefault("PERF_OUT", "build/perf-scan"));
    Files.createDirectories(dir);
    Files.writeString(dir.resolve("scan-" + posts + ".tsv"), out.toString());
  }

  private Map<String, Map<String, Object>> jobFilters() {
    Map<String, Map<String, Object>> filters = new LinkedHashMap<>();
    filters.put("region", Map.of("regionCodes", List.of("47")));
    filters.put("crop", Map.of("cropCodes", List.of("FRUIT")));
    filters.put("crop no match", Map.of("cropCodes", List.of("NONE")));
    filters.put("minWage 145000", Map.of("minWage", 145000));
    filters.put("period", Map.of("dateFrom", today, "dateTo", today.plusDays(14)));
    filters.put(
        "region+period",
        Map.of("regionCodes", List.of("47"), "dateFrom", today, "dateTo", today.plusDays(14)));
    filters.put(
        "region no match",
        Map.of("regionCodes", List.of("47"), "cropCodes", List.of("FRUIT"), "minWage", 149900));
    filters.put("10km", Map.of("location", JobSearchLocation.of(37.5, 127.0, 10)));
    filters.put("50km", Map.of("location", JobSearchLocation.of(37.5, 127.0, 50)));
    return filters;
  }

  private void measureJob(Connection c, String name, JobSort sort, Map<String, Object> filter)
      throws SQLException {
    Map<String, Object> list = new HashMap<>(filter);
    list.put("today", today);
    list.put("orderBy", sort.orderBy());
    list.put("limit", PAGE_ROWS);
    list.put("offset", 0L);
    Map<String, Object> count = new HashMap<>(filter);
    count.put("limit", 1000);
    if (filter.containsKey("location")) {
      MapperQuery located = query(JOB + "search", list);
      write(name + " " + sort, "before", List.of(), withoutHint(located), count);
      write(name + " " + sort, "after", List.of(), located, count);
      return;
    }
    write(name + " " + sort, "before", List.of(), query(JOB + "search", list), count);

    MapperQuery end =
        query(JOB + "findScanEndAndNext", Map.of("orderBy", sort.orderBy(), "offset", SCAN_OFFSET));
    Map<String, Object> last = end.rows(c).getFirst();
    JobCursor scanEnd =
        JobCursor.at(
            new JobScanEndRow(
                ((Number) last.get("id")).longValue(),
                (LocalDateTime) last.get("created_at"),
                ((Number) last.get("daily_wage")).intValue(),
                ((java.sql.Date) last.get("first_work_date")).toLocalDate()),
            sort);
    list.put("scanEnd", scanEnd);
    count.put("scanEnd", scanEnd);
    MapperQuery bounded = query(JOB + "search", list);
    write(name + " " + sort, "after", List.of(end), bounded, count);
    write(name + " " + sort, "after, no hint", List.of(end), withoutHint(bounded), count);
  }

  private void measureSeekers(Connection c, String data) throws SQLException {
    Map<String, Map<String, Object>> filters = new LinkedHashMap<>();
    filters.put("none", Map.of());
    filters.put("common word", Map.of("keyword", "성능", "searchType", "title"));
    filters.put("no match word", Map.of("keyword", "없는낱말", "searchType", "all"));
    filters.put("region", Map.of("regionCodes", List.of("47")));
    Map<String, MapperQuery> before = new LinkedHashMap<>();
    execute(
        c,
        "ALTER TABLE seeker_post DROP INDEX idx_seeker_post_status_created_id_available,"
            + " ADD INDEX idx_seeker_post_status_created (status, created_at, id)");
    for (Map.Entry<String, Map<String, Object>> filter : filters.entrySet()) {
      MapperQuery list = query(SEEKER + "search", seekerParams(filter.getValue()));
      write("seeker " + filter.getKey() + ", " + data, "before", List.of(), list, null);
      before.put(filter.getKey(), list);
    }
    execute(
        c,
        "ALTER TABLE seeker_post DROP INDEX idx_seeker_post_status_created, ADD INDEX"
            + " idx_seeker_post_status_created_id_available"
            + " (status, created_at, id, last_available_date)");
    MapperQuery end = query(SEEKER + "findScanEndAndNext", Map.of("offset", SCAN_OFFSET));
    Map<String, Object> last = end.rows(c).getFirst();
    SeekerPostCursor scanEnd =
        new SeekerPostCursor(
            (LocalDateTime) last.get("created_at"), ((Number) last.get("id")).longValue());
    for (Map.Entry<String, Map<String, Object>> filter : filters.entrySet()) {
      String name = "seeker " + filter.getKey() + ", " + data;
      write(name, "index only", List.of(), before.get(filter.getKey()), null);
      if (filter.getValue().isEmpty()) continue;
      Map<String, Object> params = seekerParams(filter.getValue());
      params.put("scanEnd", scanEnd);
      write(name, "after", List.of(end), query(SEEKER + "search", params), null);
    }
  }

  private Map<String, Object> seekerParams(Map<String, Object> filter) {
    Map<String, Object> params = new HashMap<>(filter);
    params.put("viewerId", 1L);
    params.put("today", today);
    params.put("limit", PAGE_ROWS);
    return params;
  }

  private static void seedSeekers(Connection c) throws SQLException {
    execute(c, "SET SESSION cte_max_recursion_depth = " + SEEKERS);
    execute(
        c,
        "INSERT INTO member (email, password, name, member_type, status, grade_code, created_at,"
            + " updated_at) WITH RECURSIVE seq (n) AS (SELECT 1 UNION ALL SELECT n + 1 FROM seq"
            + " WHERE n < "
            + SEEKERS
            + ") SELECT CONCAT('perf-seeker', n, '@perf.local'), 'x', CONCAT('구직자', n), 'USER',"
            + " 'ACTIVE', 'SPROUT', NOW(), NOW() FROM seq");
    execute(
        c,
        "INSERT INTO seeker_post (member_id, title, region_code, work_type_code, desired_wage,"
            + " intro, first_available_date, last_available_date, status, created_at, updated_at)"
            + " SELECT id, CONCAT('성능 구직 글 ', id), ELT(id % 17 + 1, '11', '26', '27', '28', '29',"
            + " '30', '31', '36', '41', '51', '43', '44', '52', '46', '47', '48', '50'), 'HARVEST',"
            + " 120000, '수확 작업 가능합니다', CURDATE() + INTERVAL 1 DAY, CURDATE() + INTERVAL 10 DAY,"
            + " 'OPEN', NOW() - INTERVAL id MINUTE, NOW() FROM member WHERE email LIKE"
            + " 'perf-seeker%'");
    execute(c, "ANALYZE TABLE member, seeker_post");
  }

  private MapperQuery query(String statement, Object params) {
    return MapperQuery.of(sqlSessionFactory, statement, params);
  }

  private static MapperQuery withoutHint(MapperQuery query) {
    return query.mapSql(sql -> sql.replaceAll("FORCE INDEX \\([^)]*\\)", ""));
  }

  private void write(
      String name,
      String variant,
      List<MapperQuery> first,
      MapperQuery list,
      Map<String, Object> count)
      throws SQLException {
    try (Connection c = dataSource.getConnection()) {
      List<MapperQuery> queries = new ArrayList<>(first);
      queries.add(list);
      int found = list.rows(c).size();
      if (count != null && found == PAGE_ROWS) {
        MapperQuery counted = query(JOB + "countSearch", count);
        queries.add(variant.endsWith("no hint") ? withoutHint(counted) : counted);
      }
      Cost cost = measure(c, queries, found);
      out.append(
          "%s\t%s\t%d\t%.2f\t%d%n"
              .formatted(name, variant, cost.rows(), cost.millis(), cost.found()));
    }
  }

  private static Cost measure(Connection c, List<MapperQuery> queries, int found)
      throws SQLException {
    long rows = 0;
    for (MapperQuery query : queries) {
      rows += query.rowsRead(c);
    }
    List<Double> millis = new ArrayList<>();
    for (int i = 0; i < TIMING_RUNS; i++) {
      long start = System.nanoTime();
      for (MapperQuery query : queries) {
        query.rows(c);
      }
      millis.add((System.nanoTime() - start) / 1_000_000.0);
    }
    millis.sort(null);
    return new Cost(rows, millis.get(TIMING_RUNS / 2), found);
  }

  private static void execute(Connection c, String sql) throws SQLException {
    try (Statement statement = c.createStatement()) {
      statement.execute(sql);
    }
  }
}
