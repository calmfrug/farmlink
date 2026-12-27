package com.farmlink.perf;

import com.farmlink.grade.domain.GradeChangePeriod;
import com.farmlink.job.domain.JobSort;
import com.farmlink.seeker.domain.SeekerPostCursor;
import com.farmlink.support.MapperQuery;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.UnaryOperator;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSessionFactory;
import org.flywaydb.core.Flyway;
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
class HintPerfTest {

  private static final int TIMING_RUNS = 5;
  private static final List<String> MODES = List.of("default", "histogram", "pages", "both");
  private static final int SEEKERS = 100_000;
  private static final int SMALL_ROWS = 60;
  private static final int LOCKED_ROWS = 50;
  private static final Map<String, List<String>> HISTOGRAM_COLUMNS = histogramColumns();
  private static final Map<String, UnaryOperator<String>> VARIANTS = variants();

  @Autowired DataSource dataSource;
  @Autowired SqlSessionFactory sqlSessionFactory;

  private final StringBuilder out = new StringBuilder();
  private LocalDate today;

  private record Case(String name, MapperQuery query) {}

  @Test
  @DisplayName("힌트 측정: 통계 설정 네 가지에서 힌트를 하나씩 뺀 쿼리의 계획, 읽은 행, 시간을 낸다")
  void measureHints() throws Exception {
    int posts = Integer.parseInt(System.getenv().getOrDefault("PERF_POSTS", "10000"));
    int samples = Integer.parseInt(System.getenv().getOrDefault("PERF_SAMPLES", "5"));
    int workers =
        Integer.parseInt(
            System.getenv().getOrDefault("PERF_WORKERS", String.valueOf(PerfData.DEFAULT_WORKERS)));
    String seed = System.getenv().getOrDefault("PERF_SEED", "full");
    String only = System.getenv().getOrDefault("PERF_CASES", ".*");
    try (Connection c = dataSource.getConnection()) {
      switch (seed) {
        case "full" -> PerfData.seed(c, posts, PerfData.DEFAULT_DISPUTES);
        case "posts" -> PerfData.seedPosts(c, posts, workers);
        case "seekers" -> {
          PerfData.seedPosts(c, posts, workers);
          PerfData.seedSeekers(c, SEEKERS);
        }
        default -> throw new IllegalArgumentException("PERF_SEED " + seed);
      }
      for (String mode : MODES) {
        for (int sample = 0; sample < samples; sample++) {
          refreshStatistics(c, mode);
          List<Case> cases =
              (seed.equals("seekers") ? seekerCases(c) : readCases(c))
                  .stream().filter(item -> item.name().matches(only)).toList();
          if (sample % 2 == 1) {
            PerfData.emptyBufferPool(c);
          }
          Map<MapperQuery, String> plans = new HashMap<>();
          for (Case item : cases) {
            for (MapperQuery query : distinctVariants(item).values()) {
              plans.put(query, plan(c, query));
            }
          }
          for (Case item : cases) {
            measure(c, mode, sample, item, plans);
          }
        }
      }
      if (seed.equals("full")) {
        explainLocks(c, samples);
      }
    }
    Path dir = Path.of(System.getenv().getOrDefault("PERF_OUT", "build/perf-hints"));
    Files.createDirectories(dir);
    Files.writeString(
        dir.resolve("hints-" + posts + "-" + seed + (seed.equals("posts") ? workers : "") + ".tsv"),
        out.toString());
  }

  private void explainLocks(Connection c, int samples) throws SQLException {
    try (Connection small = smallDatabase(c)) {
      for (String mode : MODES) {
        for (int sample = 0; sample < samples; sample++) {
          refreshStatistics(small, mode);
          for (Case item : lockCases(small)) {
            explainOnly(small, mode, sample, item);
          }
        }
      }
    }
  }

  private Connection smallDatabase(Connection c) throws SQLException {
    try (Statement s = c.createStatement()) {
      s.execute("CREATE DATABASE farmlink_small");
    }
    String url = c.getMetaData().getURL().replace("/farmlink?", "/farmlink_small?");
    Flyway.configure()
        .dataSource(url, "root", "root")
        .locations("classpath:db/migration")
        .load()
        .migrate();
    Connection small = DriverManager.getConnection(url, "root", "root");
    try (Statement s = small.createStatement()) {
      s.execute("SET FOREIGN_KEY_CHECKS = 0");
      s.execute("SET SESSION group_concat_max_len = 10000");
      for (String table :
          List.of("member", "job_post", "job_application", "job_offer", "work_schedule")) {
        String columns = ordinaryColumns(s, table);
        s.execute("DELETE FROM " + table);
        s.execute(
            "INSERT INTO %s (%s) SELECT %s FROM farmlink.%s %s ORDER BY id DESC LIMIT %d"
                .formatted(
                    table,
                    columns,
                    columns,
                    table,
                    table.equals("work_schedule") ? "WHERE attendance = 'PENDING'" : "",
                    SMALL_ROWS));
      }
    }
    return small;
  }

  private static String ordinaryColumns(Statement s, String table) throws SQLException {
    try (ResultSet rs =
        s.executeQuery(
            "SELECT GROUP_CONCAT(column_name ORDER BY ordinal_position) FROM"
                + " information_schema.columns WHERE table_schema = 'farmlink'"
                + " AND generation_expression = '' AND table_name = '"
                + table
                + "'")) {
      rs.next();
      return rs.getString(1);
    }
  }

  private static void refreshStatistics(Connection c, String mode) throws SQLException {
    boolean histogram = mode.equals("histogram") || mode.equals("both");
    int pages = mode.equals("pages") || mode.equals("both") ? 400 : 20;
    try (Statement s = c.createStatement()) {
      for (Map.Entry<String, List<String>> entry : HISTOGRAM_COLUMNS.entrySet()) {
        String table = entry.getKey();
        String columns = String.join(", ", entry.getValue());
        s.execute("ALTER TABLE " + table + " STATS_SAMPLE_PAGES = " + pages);
        s.execute("ANALYZE TABLE " + table);
        s.execute(
            "ANALYZE TABLE "
                + table
                + (histogram ? " UPDATE HISTOGRAM ON " : " DROP HISTOGRAM ON ")
                + columns
                + (histogram ? " WITH 200 BUCKETS" : ""));
      }
    }
  }

  private static Map<String, List<String>> histogramColumns() {
    Map<String, List<String>> columns = new LinkedHashMap<>();
    columns.put(
        "job_post",
        List.of(
            "status",
            "blinded_at",
            "region_code",
            "daily_wage",
            "latitude",
            "longitude",
            "first_work_date",
            "last_work_date",
            "created_at",
            "poster_id"));
    columns.put("member", List.of("status", "grade_locked_until"));
    columns.put(
        "job_application",
        List.of("status", "applicant_id", "canceled_by", "canceled_at", "finished_at"));
    columns.put("work_schedule", List.of("attendance", "worker_id", "checked_at"));
    columns.put("review", List.of("reviewee_id", "created_at"));
    columns.put("attendance_dispute", List.of("status", "created_at", "processed_at"));
    columns.put("job_offer", List.of("status", "worker_id"));
    columns.put(
        "seeker_post",
        List.of("status", "region_code", "blinded_at", "created_at", "last_available_date"));
    return columns;
  }

  private static Map<String, UnaryOperator<String>> variants() {
    UnaryOperator<String> force = sql -> sql.replaceAll("FORCE INDEX \\([^)]*\\)", "");
    UnaryOperator<String> order = sql -> sql.replaceAll("/\\*\\+[^*]*\\*/", "");
    UnaryOperator<String> straight = sql -> sql.replace("STRAIGHT_JOIN", "JOIN");
    Map<String, UnaryOperator<String>> variants = new LinkedHashMap<>();
    variants.put("hinted", sql -> sql);
    variants.put("-force", force);
    variants.put("-join_order", order);
    variants.put("-straight", straight);
    variants.put(
        "wide",
        sql ->
            sql.replace(
                "FORCE INDEX (idx_job_post_status_location)",
                "FORCE INDEX (idx_job_post_status_location,"
                    + " idx_job_post_region_status_first_work_date"
                    + (sql.contains("j.daily_wage >=")
                        ? ", idx_job_post_status_daily_wage)"
                        : ")")));
    variants.put("none", sql -> straight.apply(order.apply(force.apply(sql))));
    return variants;
  }

  private List<Case> readCases(Connection c) throws SQLException {
    today = PerfData.today(c);
    List<Case> cases = new ArrayList<>();
    cases.add(count("count default", Map.of()));
    cases.add(count("count viewer", Map.of("viewerId", 1L)));
    cases.add(
        count(
            "count region+period",
            Map.of("regionCodes", List.of("47"), "dateFrom", today, "dateTo", today.plusDays(14))));
    for (int radius : List.of(10, 20, 50)) {
      Map<String, Object> location = Map.of("location", location(36.5, 128.0, radius));
      cases.add(list("distance " + radius + "km", JobSort.distanceAsc, location));
      cases.add(count("count " + radius + "km", location));
    }
    Map<String, Object> wage = Map.of("location", location(36.5, 128.0, 50), "minWage", 145000);
    cases.add(list("distance 50km wage", JobSort.distanceAsc, wage));
    cases.add(count("count 50km wage", wage));
    Map<String, Object> region =
        Map.of("location", location(36.5, 128.0, 50), "regionCodes", List.of("47"));
    cases.add(list("distance 50km region", JobSort.distanceAsc, region));
    cases.add(count("count 50km region", region));
    for (JobSort sort : List.of(JobSort.latest, JobSort.wageDesc, JobSort.workDateAsc)) {
      for (String keyword : List.of("드론방제", "없는낱말")) {
        Map<String, Object> scan = new HashMap<>();
        scan.put("keyword", keyword);
        scan.put("searchType", "all");
        scan.put("scanEnd", PerfData.scanEnd(c, sort));
        cases.add(list("keyword " + sort + " " + keyword, sort, scan));
        cases.add(count("count keyword " + sort + " " + keyword, scan));
      }
    }
    for (Map<String, Object> filter :
        List.<Map<String, Object>>of(
            Map.of("regionCodes", List.of("47")),
            Map.of("minWage", 145000),
            Map.of("dateFrom", today, "dateTo", today.plusDays(7)))) {
      Map<String, Object> scan = new HashMap<>(filter);
      scan.put("keyword", "없는낱말");
      scan.put("searchType", "all");
      scan.put("scanEnd", PerfData.scanEnd(c, JobSort.latest));
      String name = " keyword " + filter.keySet().iterator().next().replaceAll("Codes|date.*", "");
      cases.add(list("list" + name + filter.size(), JobSort.latest, scan));
      cases.add(count("count" + name + filter.size(), scan));
    }
    for (Map<String, Object> filter :
        List.<Map<String, Object>>of(
            Map.of("regionCodes", List.of("47")),
            Map.of("cropCodes", List.of("FRUIT")),
            Map.of("dateFrom", today, "dateTo", today.plusDays(7)))) {
      Map<String, Object> scan = new HashMap<>(filter);
      scan.put("scanEnd", PerfData.scanEnd(c, JobSort.latest));
      String name = " filter " + filter.keySet().stream().sorted().findFirst().orElseThrow();
      cases.add(list("list" + name, JobSort.latest, scan));
      cases.add(count("count" + name, scan));
    }
    for (int radius : List.of(10, 50)) {
      Map<String, Object> location = Map.of("location", location(36.5, 128.0, radius));
      for (JobSort sort : List.of(JobSort.latest, JobSort.wageDesc, JobSort.workDateAsc)) {
        cases.add(list(sort + " " + radius + "km", sort, location));
        for (Map<String, Object> filter :
            List.<Map<String, Object>>of(
                Map.of("regionCodes", List.of("47")),
                Map.of("minWage", 145000),
                Map.of("minWage", 149900),
                Map.of("dateFrom", today, "dateTo", today.plusDays(7)))) {
          Map<String, Object> narrow = new HashMap<>(location);
          narrow.putAll(filter);
          cases.add(list(sort + " " + radius + "km " + new TreeMap<>(filter), sort, narrow));
        }
      }
    }
    Map<String, Object> poster = new HashMap<>();
    poster.put("keyword", "성능구인자12");
    poster.put("searchType", "poster");
    poster.put("scanEnd", PerfData.scanEnd(c, JobSort.latest));
    cases.add(list("keyword poster", JobSort.latest, poster));
    cases.add(count("count keyword poster", poster));
    Map<String, Object> near =
        Map.of("location", location(36.5, 128.0, 50), "keyword", "드론방제", "searchType", "all");
    cases.add(list("keyword latest 50km", JobSort.latest, near));
    cases.add(list("keyword distance 50km", JobSort.distanceAsc, near));
    for (int days : List.of(1, 7)) {
      LocalDate target = today.minusDays(1);
      cases.add(
          new Case(
              "grade changed " + days + "d",
              mapper(
                  "grade.mapper.GradeMapper.findChangedTargetIds",
                  GradeChangePeriod.between(target.minusDays(days), target, 365, 90))));
    }
    return cases;
  }

  private List<Case> seekerCases(Connection c) throws SQLException {
    today = PerfData.today(c);
    SeekerPostCursor scanEnd;
    try (Statement s = c.createStatement();
        ResultSet rs =
            s.executeQuery(
                "SELECT created_at, id FROM seeker_post WHERE status = 'OPEN'"
                    + " ORDER BY created_at DESC, id DESC LIMIT 1 OFFSET 19999")) {
      rs.next();
      scanEnd = new SeekerPostCursor(rs.getTimestamp(1).toLocalDateTime(), rs.getLong(2));
    }
    Map<String, Map<String, Object>> filters = new LinkedHashMap<>();
    filters.put("common word", Map.of("keyword", "수확", "searchType", "all"));
    filters.put("no match word", Map.of("keyword", "없는낱말", "searchType", "all"));
    filters.put("region", Map.of("regionCodes", List.of("47")));
    filters.put("no match wage", Map.of("maxWage", 50000, "wageType", "DAILY"));
    filters.put(
        "region, no match word",
        Map.of("regionCodes", List.of("47"), "keyword", "없는낱말", "searchType", "all"));
    filters.put(
        "5 regions, no match word",
        Map.of(
            "regionCodes",
            List.of("47", "48", "46", "52", "44"),
            "keyword",
            "없는낱말",
            "searchType",
            "all"));
    List<Case> cases = new ArrayList<>();
    for (Map.Entry<String, Map<String, Object>> filter : filters.entrySet()) {
      Map<String, Object> params = searchParams(filter.getValue());
      params.put("limit", 21);
      params.put("scanEnd", scanEnd);
      cases.add(
          new Case(
              "seeker " + filter.getKey(),
              mapper("seeker.mapper.SeekerPostMapper.search", params)));
    }
    return cases;
  }

  private List<Case> lockCases(Connection small) throws SQLException {
    LocalDateTime now = LocalDateTime.now();
    List<Case> cases = new ArrayList<>();
    Map<String, List<String>> statements = new LinkedHashMap<>();
    statements.put(
        "member",
        List.of(
            "member.mapper.MemberMapper.lockGradeRowsForUpdate",
            "member.mapper.MemberMapper.lockRowsForShareOrderById",
            "member.mapper.MemberMapper.lockRowsForUpdateOrderById",
            "member.mapper.MemberMapper.updateGradeLocked"));
    statements.put(
        "job_post",
        List.of(
            "job.mapper.JobMapper.findPostsForUpdate",
            "job.mapper.JobMapper.closeLocked",
            "job.mapper.JobMapper.completeLocked"));
    statements.put(
        "job_application",
        List.of(
            "application.mapper.ApplicationMapper.findByIdsForUpdate",
            "application.mapper.ApplicationMapper.cancelLocked",
            "application.mapper.ApplicationMapper.finishLocked"));
    statements.put(
        "work_schedule",
        List.of(
            "application.mapper.ApplicationMapper.lockPendingSchedulesForUpdate",
            "application.mapper.ApplicationMapper.attendLocked"));
    statements.put(
        "job_offer",
        List.of(
            "seeker.mapper.JobOfferMapper.findByIdsForUpdate",
            "seeker.mapper.JobOfferMapper.cancelBySystemLocked"));
    for (Map.Entry<String, List<String>> entry : statements.entrySet()) {
      Map<String, Object> params = new HashMap<>();
      params.put("ids", ids(small, entry.getKey()));
      params.put("now", now);
      params.put("updatedAt", now);
      params.put("checkedAt", now);
      params.put("canceledAt", now);
      params.put("finishedAt", now);
      params.put("canceledBy", "SYSTEM");
      params.put("reason", "측정");
      params.put("status", "COMPLETED");
      params.put("gradeCode", "TREE");
      for (String statement : entry.getValue()) {
        cases.add(
            new Case("lock " + statement.replaceAll(".*mapper\\.", ""), mapper(statement, params)));
      }
    }
    return cases;
  }

  private static List<Long> ids(Connection c, String table) throws SQLException {
    List<Long> ids = new ArrayList<>();
    try (Statement s = c.createStatement();
        ResultSet rs =
            s.executeQuery("SELECT id FROM " + table + " ORDER BY id LIMIT " + LOCKED_ROWS)) {
      while (rs.next()) {
        ids.add(rs.getLong(1));
      }
    }
    return ids;
  }

  private static Map<String, Object> location(double lat, double lng, int radiusKm) {
    double dLat = radiusKm / 110.0;
    double dLng = radiusKm / (110.0 * Math.cos(Math.toRadians(lat)));
    return Map.of(
        "lat",
        lat,
        "lng",
        lng,
        "radiusKm",
        radiusKm,
        "minLat",
        lat - dLat,
        "maxLat",
        lat + dLat,
        "minLng",
        lng - dLng,
        "maxLng",
        lng + dLng);
  }

  private Case count(String name, Map<String, Object> filter) {
    Map<String, Object> params = searchParams(filter);
    params.put("limit", 1001);
    return new Case(name, mapper("job.mapper.JobMapper.countSearch", params));
  }

  private Case list(String name, JobSort sort, Map<String, Object> filter) {
    Map<String, Object> params = searchParams(filter);
    params.put("orderBy", sort.orderBy());
    params.put("limit", 21);
    params.put("offset", 0L);
    return new Case(name, mapper("job.mapper.JobMapper.search", params));
  }

  private Map<String, Object> searchParams(Map<String, Object> filter) {
    Map<String, Object> params = new HashMap<>();
    params.put("today", today);
    params.putAll(filter);
    return params;
  }

  private MapperQuery mapper(String statement, Object params) {
    return MapperQuery.of(sqlSessionFactory, "com.farmlink." + statement, params);
  }

  private void measure(
      Connection c, String mode, int sample, Case item, Map<MapperQuery, String> plans)
      throws SQLException {
    for (Map.Entry<String, MapperQuery> variant : distinctVariants(item).entrySet()) {
      MapperQuery query = variant.getValue();
      String plan = plans.get(query);
      long rowsRead = query.rowsRead(c);
      List<Double> millis = new ArrayList<>();
      for (int i = 0; i < TIMING_RUNS; i++) {
        long start = System.nanoTime();
        query.rows(c);
        millis.add((System.nanoTime() - start) / 1_000_000.0);
      }
      millis.sort(null);
      write(
          mode, sample, item.name(), variant.getKey(), rowsRead, millis.get(TIMING_RUNS / 2), plan);
    }
  }

  private void explainOnly(Connection c, String mode, int sample, Case item) {
    for (Map.Entry<String, MapperQuery> variant : distinctVariants(item).entrySet()) {
      write(mode, sample, item.name(), variant.getKey(), -1, -1, plan(c, variant.getValue()));
    }
  }

  private static Map<String, MapperQuery> distinctVariants(Case item) {
    Map<String, MapperQuery> distinct = new LinkedHashMap<>();
    for (Map.Entry<String, UnaryOperator<String>> variant : VARIANTS.entrySet()) {
      MapperQuery query = item.query().mapSql(variant.getValue());
      if (distinct.values().stream().noneMatch(query::equals)) {
        distinct.put(variant.getKey(), query);
      }
    }
    return distinct;
  }

  private static String plan(Connection c, MapperQuery query) {
    List<Map<String, Object>> rows = query.explain(c);
    boolean pagedFirst = rows.stream().anyMatch(row -> "DERIVED".equals(row.get("select_type")));
    StringBuilder plan = new StringBuilder();
    for (Map<String, Object> row : rows) {
      if (pagedFirst && "PRIMARY".equals(row.get("select_type")) && !"m".equals(row.get("table"))) {
        continue;
      }
      plan.append(row.get("table"))
          .append(':')
          .append(row.get("type"))
          .append(':')
          .append(row.get("key"))
          .append(String.valueOf(row.get("Extra")).contains("filesort") ? ":filesort" : "")
          .append(' ');
    }
    return plan.toString().trim();
  }

  private void write(
      String mode, int sample, String name, String variant, long rows, double ms, String plan) {
    out.append(
        "%s\t%d\t%s\t%s\t%d\t%.2f\t%s%n".formatted(mode, sample, name, variant, rows, ms, plan));
  }
}
