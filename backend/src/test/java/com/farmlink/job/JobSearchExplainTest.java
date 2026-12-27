package com.farmlink.job;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.common.dto.CountedCursorPage;
import com.farmlink.common.search.LikeEscaper;
import com.farmlink.job.domain.JobCursor;
import com.farmlink.job.domain.JobSort;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.MapperQuery;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.mapping.ParameterMapping;
import org.apache.ibatis.session.SqlSessionFactory;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

class JobSearchExplainTest extends IntegrationTestBase {

  private static final String REGION = "47";
  private static final long VIEWER_ID = 1L;

  private static String perfUrl;
  private static LocalDate today;

  @Autowired SqlSessionFactory sqlSessionFactory;

  @BeforeAll
  static void seedTenThousandPosts() throws SQLException {
    perfUrl = recreateDatabase("farmlink_perf");
    Flyway.configure()
        .dataSource(perfUrl, dbUsername(), dbPassword())
        .locations("classpath:db/migration")
        .load()
        .migrate();
    try (Connection connection = connect()) {
      ScriptUtils.executeSqlScript(connection, new ClassPathResource("db/perf/job_post_10k.sql"));
      try (ResultSet rs = connection.createStatement().executeQuery("SELECT CURDATE()")) {
        rs.next();
        today = rs.getObject(1, LocalDate.class);
      }
    }
  }

  @Test
  @DisplayName("1만 건 시드에서 기본 목록 쿼리는 기본 검색 목록 인덱스 (status, created_at, id)를 쓴다")
  void defaultListUsesStatusCreatedIndex() throws SQLException {
    List<Map<String, Object>> plan = explain("search", listParams(null, null, null));

    assertThat(derivedTable(plan, "j").get("key"))
        .as(plan.toString())
        .isEqualTo("idx_job_post_status_created");
  }

  @Test
  @DisplayName(
      "1만 건 시드에서 기본 건수 쿼리는 job_post를 (status, blinded_at, poster_id) 인덱스로 찾아 공고 행에서 첫 작업일을 거르고 작성자를 기본키로 붙인다 (ADR-036)")
  void defaultCountStartsFromStatusBlindedPosterIndex() throws SQLException {
    assertJobPostFirstJoin(explain("countSearch", params(null, null, null)));
  }

  @Test
  @DisplayName(
      "1만 건 시드에서 로그인 사용자의 기본 건수 쿼리도 차단 서브쿼리와 함께 job_post를 (status, blinded_at, poster_id) 인덱스로 찾아 공고 행에서 첫 작업일을 거르고 작성자를 기본키로 붙인다 (ADR-036)")
  void defaultCountWithViewerStartsFromStatusBlindedPosterIndex() throws SQLException {
    Map<String, Object> params = params(null, null, null);
    params.put("viewerId", VIEWER_ID);

    assertJobPostFirstJoin(explain("countSearch", params));
  }

  private static void assertJobPostFirstJoin(List<Map<String, Object>> plan) {
    assertThat(table(plan, "j"))
        .as(plan.toString())
        .containsEntry("type", "ref")
        .containsEntry("key", "idx_job_post_status_blinded_poster")
        .containsEntry("Extra", "Using index condition; Using where");
    assertThat(table(plan, "m"))
        .as(plan.toString())
        .containsEntry("type", "eq_ref")
        .containsEntry("key", "PRIMARY");
  }

  @Test
  @DisplayName("검색 조건이 하나라도 있는 건수 쿼리에는 인덱스 힌트를 붙이지 않는다")
  void countSearchWithoutHintWhenFiltered() {
    for (NamedParams condition : filterConditions()) {
      String sql = boundSql("countSearch", condition.params()).getSql();
      assertThat(sql).as(condition.name()).contains("SELECT 1 FROM job_post j");
      assertThat(sql)
          .as(condition.name())
          .doesNotContain("FORCE INDEX (idx_job_post_status_blinded_poster)");
    }
  }

  @Test
  @DisplayName("검색 조건이 없거나 viewerId만 있는 건수 쿼리에는 인덱스 힌트를 붙인다")
  void countSearchForcesIndexWithoutFiltersOrWithViewerOnly() {
    assertThat(boundSql("countSearch", params(null, null, null)).getSql())
        .contains("FORCE INDEX (idx_job_post_status_blinded_poster)");

    Map<String, Object> viewerOnly = params(null, null, null);
    viewerOnly.put("viewerId", VIEWER_ID);
    assertThat(boundSql("countSearch", viewerOnly).getSql())
        .contains("FORCE INDEX (idx_job_post_status_blinded_poster)");
  }

  private static List<NamedParams> filterConditions() {
    List<NamedParams> conditions = new ArrayList<>();
    Map<String, Object> keyword = params(null, null, null);
    putKeyword(keyword, "일손", "all");
    conditions.add(new NamedParams("keyword", keyword));
    Map<String, Object> region = params(null, null, null);
    region.put("regionCodes", List.of(REGION));
    conditions.add(new NamedParams("regionCodes", region));
    Map<String, Object> crop = params(null, null, null);
    crop.put("cropCodes", List.of("FRUIT"));
    conditions.add(new NamedParams("cropCodes", crop));
    Map<String, Object> workType = params(null, null, null);
    workType.put("workTypeCodes", List.of("HARVEST"));
    conditions.add(new NamedParams("workTypeCodes", workType));
    Map<String, Object> minWage = params(null, null, null);
    minWage.put("minWage", 100000);
    conditions.add(new NamedParams("minWage", minWage));
    Map<String, Object> dateFrom = params(null, null, null);
    dateFrom.put("dateFrom", today);
    conditions.add(new NamedParams("dateFrom", dateFrom));
    Map<String, Object> dateTo = params(null, null, null);
    dateTo.put("dateTo", today);
    conditions.add(new NamedParams("dateTo", dateTo));
    Map<String, Object> location = params(null, null, null);
    location.put("location", location());
    conditions.add(new NamedParams("location", location));
    return conditions;
  }

  @Test
  @DisplayName(
      "[JOB-08] 1만 건 시드에서 기준 위치·기본 반경 목록·건수 쿼리의 j 행은 (status, latitude, longitude) 인덱스의 range다")
  void radiusQueriesUseLocationIndexRange() throws SQLException {
    Map<String, Object> list = listParams(null, null, null);
    list.put("location", location());
    Map<String, Object> count = params(null, null, null);
    count.put("location", location());

    List<Map<String, Object>> listPlan = explain("search", list);
    assertThat(derivedTable(listPlan, "j"))
        .as(listPlan.toString())
        .containsEntry("type", "range")
        .containsEntry("key", "idx_job_post_status_location");
    List<Map<String, Object>> countPlan = explain("countSearch", count);
    assertThat(table(countPlan, "j"))
        .as(countPlan.toString())
        .containsEntry("type", "range")
        .containsEntry("key", "idx_job_post_status_location");
  }

  @Test
  @DisplayName("[JOB-08] 1만 건 시드에서 distanceAsc 목록 쿼리의 j 행도 위치 인덱스의 range다")
  void distanceAscListUsesLocationIndexRange() throws SQLException {
    Map<String, Object> list = listParams(null, null, null);
    list.put("location", location());
    list.put("orderBy", "distance_m ASC, j.id DESC");

    List<Map<String, Object>> plan = explain("search", list);

    assertThat(derivedTable(plan, "j"))
        .as(plan.toString())
        .containsEntry("type", "range")
        .containsEntry("key", "idx_job_post_status_location");
  }

  @Test
  @DisplayName("[JOB-08] 1만 건 시드에서 위치 조건이 넓은 상자여도 distanceAsc 목록과 건수 쿼리의 j는 위치 인덱스의 range다 (#615)")
  void broadLocationDistanceAscAndCountUseLocationIndexRange() throws SQLException {
    Map<String, Object> list = listParams(null, null, null);
    list.put("location", broadLocation());
    list.put("orderBy", "distance_m ASC, j.id DESC");
    Map<String, Object> count = params(null, null, null);
    count.put("location", broadLocation());

    List<Map<String, Object>> listPlan = explain("search", list);
    assertThat(derivedTable(listPlan, "j"))
        .as(listPlan.toString())
        .containsEntry("type", "range")
        .containsEntry("key", "idx_job_post_status_location");
    List<Map<String, Object>> countPlan = explain("countSearch", count);
    assertThat(table(countPlan, "j"))
        .as(countPlan.toString())
        .containsEntry("type", "range")
        .containsEntry("key", "idx_job_post_status_location");
    assertThat(boundSql("search", list).getSql())
        .contains(
            "FORCE INDEX (idx_job_post_status_location, idx_job_post_region_status_first_work_date)");
    assertThat(boundSql("countSearch", count).getSql())
        .contains(
            "FORCE INDEX (idx_job_post_status_location, idx_job_post_region_status_first_work_date)");
  }

  @Test
  @DisplayName(
      "[JOB-08] 1만 건 시드에서 넓은 위치에 최소 일당 145000을 더한 distanceAsc 목록과 건수 쿼리의 j는 일당 인덱스를 쓴다 (#615)")
  void broadLocationWithMinWageUsesDailyWageIndex() throws SQLException {
    Map<String, Object> list = listParams(null, null, null);
    list.put("location", broadLocation());
    list.put("orderBy", "distance_m ASC, j.id DESC");
    list.put("minWage", 145000);
    Map<String, Object> count = params(null, null, null);
    count.put("location", broadLocation());
    count.put("minWage", 145000);

    List<Map<String, Object>> listPlan = explain("search", list);
    assertThat(derivedTable(listPlan, "j").get("key"))
        .as(listPlan.toString())
        .isEqualTo("idx_job_post_status_daily_wage");
    List<Map<String, Object>> countPlan = explain("countSearch", count);
    assertThat(table(countPlan, "j").get("key"))
        .as(countPlan.toString())
        .isEqualTo("idx_job_post_status_daily_wage");
  }

  @Test
  @DisplayName("[JOB-08] 1만 건 시드에서 넓은 위치에 지역+기간을 더한 distanceAsc 목록과 건수 쿼리의 j는 지역+기간 인덱스를 쓴다 (#615)")
  void broadLocationWithRegionPeriodUsesRegionIndex() throws SQLException {
    Map<String, Object> list = listParams(REGION, today, today.plusDays(14));
    list.put("location", broadLocation());
    list.put("orderBy", "distance_m ASC, j.id DESC");
    Map<String, Object> count = params(REGION, today, today.plusDays(14));
    count.put("location", broadLocation());

    List<Map<String, Object>> listPlan = explain("search", list);
    assertThat(derivedTable(listPlan, "j").get("key"))
        .as(listPlan.toString())
        .isEqualTo("idx_job_post_region_status_first_work_date");
    List<Map<String, Object>> countPlan = explain("countSearch", count);
    assertThat(table(countPlan, "j").get("key"))
        .as(countPlan.toString())
        .isEqualTo("idx_job_post_region_status_first_work_date");
  }

  @Test
  @DisplayName(
      "[JOB-08] 같은 위치의 latest·wageDesc·workDateAsc 목록도 위치 인덱스의 range로 읽는다. 정렬 인덱스로 OPEN 공고를 훑지 않는다 (#660)")
  void nonDistanceSortsWithLocationReadLocationIndex() throws SQLException {
    for (JobSort sort : List.of(JobSort.latest, JobSort.wageDesc, JobSort.workDateAsc)) {
      Map<String, Object> list = listParams(null, null, null);
      list.put("location", broadLocation());
      list.put("orderBy", sort.orderBy());

      assertThat(boundSql("search", list).getSql())
          .as(sort.name())
          .contains("FORCE INDEX (idx_job_post_status_location)");
      assertThat(derivedTable(explain("search", list), "j"))
          .as(sort.name())
          .containsEntry("type", "range")
          .containsEntry("key", "idx_job_post_status_location");
    }
  }

  private record SortExpectation(String key, boolean expectsFilesort) {}

  @Test
  @DisplayName(
      "1만 건 시드에서 공고 목록은 조건 없음과 로그인 모두 정렬마다 정렬 인덱스로 읽고 안쪽 j에 filesort가 없다. distanceAsc는 거리 계산 값으로 정렬하므로 반경 경계 상자 안의 행을 모두 읽고 정렬한다 (#602)")
  void listSortsUseSortIndexesWithoutFilesort() throws SQLException {
    for (JobSort sort : JobSort.values()) {
      for (Long viewerId : Arrays.asList(null, VIEWER_ID)) {
        Map<String, Object> params = listParams(null, null, null);
        params.put("orderBy", sort.orderBy());
        if (viewerId != null) {
          params.put("viewerId", viewerId);
        }
        SortExpectation expected =
            switch (sort) {
              case latest -> new SortExpectation("idx_job_post_status_created", false);
              case wageDesc -> new SortExpectation("idx_job_post_status_daily_wage", false);
              case workDateAsc -> new SortExpectation("idx_job_post_status_first_work_date", false);
              case distanceAsc -> {
                params.put("location", location());
                yield new SortExpectation("idx_job_post_status_location", true);
              }
            };
        List<Map<String, Object>> plan = explain("search", params);
        Map<String, Object> j = derivedTable(plan, "j");
        String description = sort + " viewerId=" + viewerId + " " + plan;
        assertThat(j.get("key")).as(description).isEqualTo(expected.key());
        if (expected.expectsFilesort()) {
          assertThat(j.get("type")).as(description).isEqualTo("range");
          assertThat(String.valueOf(j.get("Extra"))).as(description).contains("Using filesort");
        } else {
          assertThat(String.valueOf(j.get("Extra")))
              .as(description)
              .doesNotContain("Using filesort");
        }
      }
    }
  }

  @Test
  @DisplayName("1만 건 시드에서 커서 다음 쪽은 조건 없음과 로그인 모두 안쪽 j를 정렬 인덱스의 range로 읽고 filesort가 없다 (#603)")
  void cursorPagesReadSortIndexRange() throws SQLException {
    Map<JobCursor, String> cursors =
        Map.of(
            new JobCursor(JobSort.latest, today.atStartOfDay(), 5000),
                "idx_job_post_status_created",
            new JobCursor(JobSort.wageDesc, 120000, 5000), "idx_job_post_status_daily_wage",
            new JobCursor(JobSort.workDateAsc, today.plusDays(5), 5000),
                "idx_job_post_status_first_work_date");
    for (Map.Entry<JobCursor, String> cursor : cursors.entrySet()) {
      for (Long viewerId : Arrays.asList(null, VIEWER_ID)) {
        Map<String, Object> params = listParams(null, null, null);
        params.put("orderBy", cursor.getKey().sort().orderBy());
        params.put("after", cursor.getKey());
        params.put("viewerId", viewerId);

        List<Map<String, Object>> plan = explain("search", params);
        Map<String, Object> j = derivedTable(plan, "j");

        String description = cursor.getKey() + " viewerId=" + viewerId + " " + plan;
        assertThat(j)
            .as(description)
            .containsEntry("type", "range")
            .containsEntry("key", cursor.getValue());
        assertThat(String.valueOf(j.get("Extra"))).as(description).doesNotContain("Using filesort");
      }
    }
  }

  @Test
  @DisplayName("1만 건 시드에서 살필 끝을 정한 검색어 목록과 건수는 세 정렬 모두 정렬 인덱스의 range로 읽고 목록에 filesort가 없다 (#604)")
  void keywordScanReadsSortIndexRange() throws SQLException {
    Map<JobCursor, String> ends =
        Map.of(
            new JobCursor(JobSort.latest, today.atStartOfDay(), 5000),
                "idx_job_post_status_created",
            new JobCursor(JobSort.wageDesc, 145000, 5000), "idx_job_post_status_daily_wage",
            new JobCursor(JobSort.workDateAsc, today.plusDays(5), 5000),
                "idx_job_post_status_first_work_date");
    for (Map.Entry<JobCursor, String> end : ends.entrySet()) {
      Map<String, Object> list = listParams(null, null, null);
      putKeyword(list, "블루베리", "all");
      list.put("orderBy", end.getKey().sort().orderBy());
      list.put("scanEnd", end.getKey());
      Map<String, Object> count = keywordCountParams("블루베리", "all");
      count.put("scanEnd", end.getKey());

      List<Map<String, Object>> listPlan = explain("search", list);
      List<Map<String, Object>> countPlan = explain("countSearch", count);

      assertThat(derivedTable(listPlan, "j"))
          .as(listPlan.toString())
          .containsEntry("type", "range")
          .containsEntry("key", end.getValue());
      assertThat(String.valueOf(derivedTable(listPlan, "j").get("Extra")))
          .as(listPlan.toString())
          .doesNotContain("Using filesort");
      assertThat(table(countPlan, "j"))
          .as(countPlan.toString())
          .containsEntry("type", "range")
          .containsEntry("key", end.getValue());
    }
  }

  @Test
  @DisplayName("1만 건 시드에서 두 번째 살핀 범위의 목록과 살필 끝 찾기는 세 정렬 모두 정렬 인덱스의 range로 읽고 filesort가 없다 (#604)")
  void nextScanReadsSortIndexRange() throws SQLException {
    Map<JobCursor, JobCursor> ranges =
        Map.of(
            new JobCursor(JobSort.latest, today.atStartOfDay(), 5000),
                new JobCursor(JobSort.latest, today.minusDays(3).atStartOfDay(), 1),
            new JobCursor(JobSort.wageDesc, 145000, 5000),
                new JobCursor(JobSort.wageDesc, 140000, 1),
            new JobCursor(JobSort.workDateAsc, today.plusDays(5), 5000),
                new JobCursor(JobSort.workDateAsc, today.plusDays(9), 1));
    for (Map.Entry<JobCursor, JobCursor> range : ranges.entrySet()) {
      JobSort sort = range.getKey().sort();
      String index =
          switch (sort) {
            case wageDesc -> "idx_job_post_status_daily_wage";
            case workDateAsc -> "idx_job_post_status_first_work_date";
            default -> "idx_job_post_status_created";
          };
      Map<String, Object> list = listParams(null, null, null);
      putKeyword(list, "블루베리", "all");
      list.put("orderBy", sort.orderBy());
      list.put("after", range.getKey());
      list.put("scanEnd", range.getValue());
      Map<String, Object> end = new HashMap<>();
      end.put("orderBy", sort.orderBy());
      end.put("after", range.getKey());
      end.put("offset", 1000);

      for (List<Map<String, Object>> plan :
          List.of(explain("search", list), explain("findScanEndAndNext", end))) {
        assertThat(derivedTable(plan, "j"))
            .as(plan.toString())
            .containsEntry("type", "range")
            .containsEntry("key", index);
        assertThat(String.valueOf(derivedTable(plan, "j").get("Extra")))
            .as(plan.toString())
            .doesNotContain("Using filesort");
      }
    }
  }

  @Test
  @DisplayName("1만 건 시드에서 기준 위치와 검색어를 함께 쓴 목록은 정렬, 최소 일당, 지역이 무엇이든 위치 인덱스로 읽는다 (#604)")
  void keywordWithLocationReadsLocationIndex() throws SQLException {
    for (JobSort sort : JobSort.values()) {
      for (boolean narrowed : List.of(false, true)) {
        Map<String, Object> params = listParams(narrowed ? "47" : null, null, null);
        putKeyword(params, "블루베리", "all");
        params.put("orderBy", sort.orderBy());
        params.put("location", location());
        params.put("minWage", narrowed ? 10000 : null);

        Map<String, Object> sql = new HashMap<>(params);
        assertThat(boundSql("search", sql).getSql())
            .contains("FORCE INDEX (idx_job_post_status_location)");
        assertThat(derivedTable(explain("search", params), "j"))
            .as(sort + " narrowed=" + narrowed)
            .containsEntry("type", "range")
            .containsEntry("key", "idx_job_post_status_location");
      }
    }
  }

  @Test
  @DisplayName("1만 건 시드에서 최소 일당 140000 이상 wageDesc 목록의 안쪽 j는 정렬 인덱스로 읽고 filesort가 없다 (#602)")
  void wageDescWithMinWageUsesDailyWageIndexWithoutFilesort() throws SQLException {
    Map<String, Object> params = listParams(null, null, null);
    params.put("orderBy", JobSort.wageDesc.orderBy());
    params.put("minWage", 140000);

    List<Map<String, Object>> plan = explain("search", params);
    Map<String, Object> j = derivedTable(plan, "j");

    assertThat(j.get("key")).as(plan.toString()).isEqualTo("idx_job_post_status_daily_wage");
    assertThat(String.valueOf(j.get("Extra"))).as(plan.toString()).doesNotContain("Using filesort");
  }

  @Test
  @DisplayName("1만 건 시드에서 지역+기간 목록 쿼리는 지역 + 기간 조건 인덱스를 쓴다")
  void regionPeriodListUsesRegionIndex() throws SQLException {
    List<Map<String, Object>> plan =
        explain("search", listParams(REGION, today, today.plusDays(14)));

    assertThat(derivedTable(plan, "j").get("key"))
        .as(plan.toString())
        .isEqualTo("idx_job_post_region_status_first_work_date");
  }

  @Test
  @DisplayName("1만 건 시드에서 지역+기간 건수 쿼리는 지역 + 기간 조건 인덱스를 쓴다")
  void regionPeriodCountUsesRegionIndex() throws SQLException {
    List<Map<String, Object>> plan =
        explain("countSearch", params(REGION, today, today.plusDays(14)));

    assertThat(table(plan, "j").get("key"))
        .as(plan.toString())
        .isEqualTo("idx_job_post_region_status_first_work_date");
  }

  @Test
  @DisplayName("1만 건 시드에서 검색어 목록·건수 쿼리의 j 행은 상태 인덱스로 OPEN을 읽고 Using where로 거른다 (ADR-047)")
  void keywordQueriesReadStatusIndex() throws SQLException {
    for (String searchType : List.of("all", "title", "content", "poster")) {
      Map<String, Object> list = listParams(null, null, null);
      list.put("keyword", "세");
      list.put("searchType", searchType);
      List<Map<String, Object>> listPlan = explain("search", list);
      assertThat(derivedTable(listPlan, "j").get("key"))
          .as(listPlan.toString())
          .isEqualTo("idx_job_post_status_created");

      Map<String, Object> count = params(null, null, null);
      count.put("keyword", "세");
      count.put("searchType", searchType);
      List<Map<String, Object>> countPlan = explain("countSearch", count);
      assertThat((String) table(countPlan, "j").get("key"))
          .as(countPlan.toString())
          .startsWith("idx_job_post_status_");
      assertThat(
              String.valueOf(table(countPlan, "j").get("Extra"))
                  + table(countPlan, "m").get("Extra"))
          .as(countPlan.toString())
          .contains("Using where");
    }
  }

  @Test
  @DisplayName(
      "[JOB-03] 1만 건 시드에서 2자 이상 한글 검색어 일손도 all·title·content 목록·건수 쿼리가 상태 인덱스로 읽고 fulltext 행이 없다")
  void koreanKeywordQueriesReadStatusIndexWithoutFulltext() throws SQLException {
    for (String searchType : List.of("all", "title", "content")) {
      List<Map<String, Object>> listPlan = explain("search", keywordListParams("일손", searchType));
      assertThat((String) derivedTable(listPlan, "j").get("key"))
          .as(listPlan.toString())
          .startsWith("idx_job_post_status_");
      assertThat(listPlan)
          .as(listPlan.toString())
          .noneMatch(row -> "fulltext".equals(row.get("type")));

      List<Map<String, Object>> countPlan =
          explain("countSearch", keywordCountParams("일손", searchType));
      assertThat((String) table(countPlan, "j").get("key"))
          .as(countPlan.toString())
          .startsWith("idx_job_post_status_");
      assertThat(countPlan)
          .as(countPlan.toString())
          .noneMatch(row -> "fulltext".equals(row.get("type")));
    }
  }

  @Test
  @DisplayName("1만 건 시드에서 검색 목록 쿼리는 안쪽 파생 테이블에서 j와 m만 조인하고 바깥은 j를 기본키로 붙여 다시 정렬한다 (ADR-095)")
  void listPicksPageFirstThenJoinsCodesAndMember() throws SQLException {
    List<List<Map<String, Object>>> plans = new ArrayList<>();
    plans.add(explain("search", listParams(null, null, null)));
    for (String searchType : List.of("all", "title", "content", "poster")) {
      plans.add(explain("search", keywordListParams("세", searchType)));
    }

    for (List<Map<String, Object>> plan : plans) {
      List<Map<String, Object>> derived =
          plan.stream().filter(row -> "DERIVED".equals(row.get("select_type"))).toList();
      Object page = table(derived, "j").get("id");
      assertThat(derived)
          .as(plan.toString())
          .filteredOn(row -> page.equals(row.get("id")))
          .extracting(row -> row.get("table"))
          .containsExactlyInAnyOrder("j", "m");
      assertThat(primaryTable(plan, "j"))
          .as(plan.toString())
          .containsEntry("type", "eq_ref")
          .containsEntry("key", "PRIMARY");
      assertThat(plan)
          .as(plan.toString())
          .anyMatch(row ->
              "PRIMARY".equals(row.get("select_type"))
                  && String.valueOf(row.get("Extra")).contains("Using filesort"));
    }
  }

  @Test
  @DisplayName("[JOB-03] 1만 건 시드에서 페이지 먼저 고르는 목록은 정렬·필터·쪽마다 기준 쿼리와 같은 순서와 거리 값을 돌려주고 필터마다 결과가 있다")
  void listPageMatchesSingleStageReference() throws SQLException {
    List<NamedParams> filters = resultFilters();
    for (JobSort sort : JobSort.values()) {
      for (NamedParams filter : filters) {
        boolean hasLocation = filter.params().get("location") != null;
        if (sort == JobSort.distanceAsc && !hasLocation) {
          continue;
        }
        Map<String, Object> base = new HashMap<>(filter.params());
        base.put("orderBy", sort.orderBy());
        base.put("today", today);
        base.put("limit", 20);
        long total = count(base);
        assertThat(total).as("%s %s 결과가 비어 있다", sort, filter.name()).isPositive();
        long lastOffset = ((total - 1) / 20) * 20;
        for (long offset : List.of(0L, 20L, lastOffset)) {
          Map<String, Object> params = new HashMap<>(base);
          params.put("offset", offset);
          List<PageRow> actual = searchRows(params);
          List<PageRow> expected = referenceRows(params);
          String description = sort + " " + filter.name() + " offset " + offset;

          assertThat(actual.stream().map(PageRow::id).toList())
              .as(description)
              .containsExactlyElementsOf(expected.stream().map(PageRow::id).toList());
          if (hasLocation) {
            assertThat(actual.stream().map(PageRow::distanceM).toList())
                .as(description)
                .doesNotContainNull()
                .containsExactlyElementsOf(expected.stream().map(PageRow::distanceM).toList());
          }
        }
      }
    }
  }

  @Test
  @DisplayName("1만 건 시드에서 정렬별 목록, 건수, 검색어, 위치 검색은 읽는 행이 상한 이하다 (#610)")
  void searchReadsWithinLimits() throws SQLException {
    for (JobSort sort : List.of(JobSort.latest, JobSort.wageDesc, JobSort.workDateAsc)) {
      Map<String, Object> list = listParams(null, null, null);
      list.put("orderBy", sort.orderBy());
      assertReadsWithin(sort + " 목록", 600, "search", list);
      list.put("viewerId", VIEWER_ID);
      assertReadsWithin(sort + " 로그인 목록", 700, "search", list);
    }
    assertReadsWithin("기본 건수", 3_000, "countSearch", params(null, null, null));

    LocalDate end = today.plusDays(14);
    assertReadsWithin("지역+기간 목록", 800, "search", listParams(REGION, today, end));
    assertReadsWithin("지역+기간 건수", 800, "countSearch", params(REGION, today, end));

    JobCursor scanEnd = new JobCursor(JobSort.latest, today.minusDays(30).atStartOfDay(), 1);
    Map<String, Object> keywordList = keywordListParams("없는낱말", "all");
    keywordList.put("scanEnd", scanEnd);
    assertReadsWithin("없는 검색어 목록", 15_000, "search", keywordList);
    Map<String, Object> keywordCount = keywordCountParams("없는낱말", "all");
    keywordCount.put("scanEnd", scanEnd);
    assertReadsWithin("없는 검색어 건수", 15_000, "countSearch", keywordCount);

    Map<String, Object> filterList = listParams(null, null, null);
    filterList.put("cropCodes", List.of("NONE"));
    filterList.put("scanEnd", scanEnd);
    assertReadsWithin("맞는 공고가 없는 필터 목록", 15_000, "search", filterList);
    Map<String, Object> filterCount = params(null, null, null);
    filterCount.put("cropCodes", List.of("NONE"));
    filterCount.put("scanEnd", scanEnd);
    assertReadsWithin("맞는 공고가 없는 필터 건수", 15_000, "countSearch", filterCount);

    for (JobSort sort : JobSort.values()) {
      Map<String, Object> near = listParams(null, null, null);
      near.put("orderBy", sort.orderBy());
      near.put("location", location());
      assertReadsWithin("10km " + sort + " 목록", 500, "search", near);
    }
    Map<String, Object> nearCount = params(null, null, null);
    nearCount.put("location", location());
    assertReadsWithin("10km 건수", 200, "countSearch", nearCount);

    LocalDate day = today.plusDays(5);
    Map<String, Object> dayList = listParams(null, day, day);
    dayList.put("scanEnd", scanEnd);
    Map<String, Object> dayCount = params(null, day, day);
    dayCount.put("scanEnd", scanEnd);
    assertReadsWithin("하루 목록", 2_000, "search", dayList);
    assertReadsWithin("하루 건수", 15_000, "countSearch", dayCount);
    Map<String, Object> hourlyList = listParams(null, null, null);
    hourlyList.put("wageType", "HOURLY");
    hourlyList.put("scanEnd", scanEnd);
    assertReadsWithin("시급 목록", 15_000, "search", hourlyList);
    Map<String, Object> hourlyCount = params(null, null, null);
    hourlyCount.put("wageType", "HOURLY");
    hourlyCount.put("scanEnd", scanEnd);
    assertReadsWithin("시급 건수", 15_000, "countSearch", hourlyCount);

    assertReadsWithin("날짜별 수", 45_000, "countByDate", dateCountParams(20_000));
    assertReadsWithin("최근 100건의 날짜별 수", 1_000, "countByDate", dateCountParams(100));
    Map<String, Object> nearDates = dateCountParams(20_000);
    nearDates.put("location", location());
    assertReadsWithin("10km 날짜별 수", 300, "countByDate", nearDates);
  }

  @Test
  @DisplayName("[JOB-03] 살필 범위를 최신 1,000건으로 줄이면 날짜별 수는 같은 끝까지만 살핀 하루 검색 건수와 같다 (#809)")
  void dateCountsStopAtSearchScanEnd() throws SQLException {
    int scanMax = 1_000;
    JobCursor scanEnd;
    List<Map<String, Object>> counts;
    try (Connection connection = connect()) {
      Map<String, Object> last =
          MapperQuery.of(
                  sqlSessionFactory,
                  "com.farmlink.job.mapper.JobMapper.findScanEndAndNext",
                  Map.of("orderBy", JobSort.latest.orderBy(), "offset", scanMax - 1))
              .rows(connection)
              .getFirst();
      scanEnd =
          new JobCursor(
              JobSort.latest,
              (LocalDateTime) last.get("created_at"),
              ((Number) last.get("id")).longValue());
      counts =
          MapperQuery.of(
                  sqlSessionFactory,
                  "com.farmlink.job.mapper.JobMapper.countByDate",
                  dateCountParams(scanMax))
              .rows(connection);
    }

    assertThat(counts).hasSizeGreaterThan(10);
    long total = 0;
    for (Map<String, Object> row : counts) {
      LocalDate date = ((java.sql.Date) row.get("work_date")).toLocalDate();
      Map<String, Object> oneDay = params(null, date, date);
      oneDay.put("scanEnd", scanEnd);
      long count = ((Number) row.get("count")).longValue();
      assertThat(count).as(date.toString()).isEqualTo(count(oneDay));
      total += count;
    }
    assertThat(total).isBetween(1L, (long) scanMax);
  }

  private static Map<String, Object> dateCountParams(int scanMax) {
    Map<String, Object> params = params(null, today, today.plusDays(41));
    params.put("scanMax", scanMax);
    return params;
  }

  private void assertReadsWithin(
      String name, long limit, String statement, Map<String, Object> params) throws SQLException {
    MapperQuery query =
        MapperQuery.of(sqlSessionFactory, "com.farmlink.job.mapper.JobMapper." + statement, params);
    try (Connection connection = connect()) {
      assertThat(query.rowsRead(connection))
          .as(() -> name + " " + query.explain(connection))
          .isBetween(1L, limit);
    }
  }

  private record NamedParams(String name, Map<String, Object> params) {}

  private record PageRow(long id, Double distanceM) {}

  private List<NamedParams> resultFilters() {
    List<NamedParams> filters = new ArrayList<>();
    filters.add(new NamedParams("없음", params(null, null, null)));
    for (String searchType : List.of("all", "title", "content", "poster")) {
      Map<String, Object> keyword = params(null, null, null);
      putKeyword(keyword, keywordFor(searchType), searchType);
      filters.add(new NamedParams("검색어 " + searchType, keyword));
    }
    filters.add(new NamedParams("지역+기간", params(REGION, today, today.plusDays(14))));
    Map<String, Object> location = params(null, null, null);
    location.put("location", broadLocation());
    filters.add(new NamedParams("location", location));
    Map<String, Object> viewer = params(null, null, null);
    viewer.put("viewerId", VIEWER_ID);
    filters.add(new NamedParams("로그인 회원", viewer));
    Map<String, Object> keywordRegion = params(REGION, null, null);
    putKeyword(keywordRegion, "일손", "all");
    filters.add(new NamedParams("검색어+지역", keywordRegion));
    return filters;
  }

  private static String keywordFor(String searchType) {
    return switch (searchType) {
      case "title" -> "성능";
      case "poster" -> "성능구인자";
      default -> "일손";
    };
  }

  private static Map<String, Object> broadLocation() {
    Map<String, Object> location = new HashMap<>();
    location.put("lat", 36.0);
    location.put("lng", 127.5);
    location.put("radiusKm", 1000);
    location.put("minLat", 30.0);
    location.put("maxLat", 42.0);
    location.put("minLng", 118.0);
    location.put("maxLng", 138.0);
    return location;
  }

  private long count(Map<String, Object> filter) throws SQLException {
    Map<String, Object> params = new HashMap<>(filter);
    params.put("limit", Integer.MAX_VALUE);
    BoundSql bound = boundSql("countSearch", params);
    try (Connection connection = connect();
        PreparedStatement ps = connection.prepareStatement(bound.getSql())) {
      bindValues(ps, parameterValues(bound, params));
      try (ResultSet rs = ps.executeQuery()) {
        rs.next();
        return rs.getLong(1);
      }
    }
  }

  private List<PageRow> searchRows(Map<String, Object> params) throws SQLException {
    BoundSql bound = boundSql("search", params);
    return pageRows(bound.getSql(), parameterValues(bound, params));
  }

  private List<PageRow> referenceRows(Map<String, Object> params) throws SQLException {
    BoundSql bound = boundSql("countSearch", params);
    Map<?, ?> location = (Map<?, ?>) params.get("location");
    String select = "SELECT j.id, ";
    List<Object> values = new ArrayList<>();
    if (location != null) {
      select += "ST_Distance_Sphere(POINT(j.longitude, j.latitude), POINT(?, ?)) AS distance_m";
      values.add(location.get("lng"));
      values.add(location.get("lat"));
    } else {
      select += "CAST(NULL AS DOUBLE) AS distance_m";
    }
    String counted = bound.getSql();
    String sql =
        counted
                .substring(counted.indexOf("SELECT 1"), counted.lastIndexOf("LIMIT ?"))
                .replace("SELECT 1 ", select + " ")
            + " ORDER BY "
            + params.get("orderBy")
            + " LIMIT ? OFFSET ?";
    List<Object> countValues = parameterValues(bound, params);
    values.addAll(countValues.subList(0, countValues.size() - 1));
    values.add(params.get("limit"));
    values.add(params.get("offset"));
    return pageRows(sql, values);
  }

  private List<PageRow> pageRows(String sql, List<Object> values) throws SQLException {
    List<PageRow> rows = new ArrayList<>();
    try (Connection connection = connect();
        PreparedStatement ps = connection.prepareStatement(sql)) {
      bindValues(ps, values);
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          rows.add(new PageRow(rs.getLong("id"), (Double) rs.getObject("distance_m")));
        }
      }
    }
    return rows;
  }

  private BoundSql boundSql(String statement, Map<String, Object> params) {
    return sqlSessionFactory
        .getConfiguration()
        .getMappedStatement("com.farmlink.job.mapper.JobMapper." + statement)
        .getBoundSql(params);
  }

  private List<Object> parameterValues(BoundSql bound, Map<String, Object> params) {
    List<Object> values = new ArrayList<>();
    for (ParameterMapping mapping : bound.getParameterMappings()) {
      String property = mapping.getProperty();
      values.add(
          bound.hasAdditionalParameter(property)
              ? bound.getAdditionalParameter(property)
              : sqlSessionFactory.getConfiguration().newMetaObject(params).getValue(property));
    }
    return values;
  }

  private static void bindValues(PreparedStatement ps, List<Object> values) throws SQLException {
    for (int i = 0; i < values.size(); i++) {
      ps.setObject(i + 1, values.get(i));
    }
  }

  private static Map<String, Object> keywordListParams(String keyword, String searchType) {
    Map<String, Object> params = listParams(null, null, null);
    putKeyword(params, keyword, searchType);
    return params;
  }

  private static Map<String, Object> keywordCountParams(String keyword, String searchType) {
    Map<String, Object> params = params(null, null, null);
    putKeyword(params, keyword, searchType);
    return params;
  }

  private static void putKeyword(Map<String, Object> params, String keyword, String searchType) {
    params.put("keyword", LikeEscaper.escape(keyword));
    params.put("searchType", searchType);
  }

  private static Map<String, Object> location() {
    double lat = 37.5;
    double lng = 127.0;
    double dLat = 10 / 110.0;
    double dLng = 10 / (110.0 * Math.cos(Math.toRadians(lat)));
    Map<String, Object> location = new HashMap<>();
    location.put("lat", lat);
    location.put("lng", lng);
    location.put("radiusKm", 10);
    location.put("minLat", lat - dLat);
    location.put("maxLat", lat + dLat);
    location.put("minLng", lng - dLng);
    location.put("maxLng", lng + dLng);
    return location;
  }

  private static Map<String, Object> params(
      String regionCode, LocalDate dateFrom, LocalDate dateTo) {
    Map<String, Object> params = new HashMap<>();
    params.put("regionCodes", regionCode == null ? null : List.of(regionCode));
    params.put("dateFrom", dateFrom);
    params.put("dateTo", dateTo);
    params.put("today", today);
    params.put("limit", CountedCursorPage.TOTAL_MAX);
    return params;
  }

  private static Map<String, Object> listParams(
      String regionCode, LocalDate dateFrom, LocalDate dateTo) {
    Map<String, Object> params = params(regionCode, dateFrom, dateTo);
    params.put("orderBy", "j.created_at DESC, j.id DESC");
    params.put("limit", 20);
    params.put("offset", 0L);
    return params;
  }

  private List<Map<String, Object>> explain(String statement, Map<String, Object> params)
      throws SQLException {
    BoundSql bound = boundSql(statement, params);
    List<Map<String, Object>> rows = new ArrayList<>();
    try (Connection connection = connect();
        PreparedStatement ps = connection.prepareStatement("EXPLAIN " + bound.getSql())) {
      bindValues(ps, parameterValues(bound, params));
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          Map<String, Object> row = new LinkedHashMap<>();
          for (String column :
              List.of("id", "select_type", "table", "type", "key", "rows", "Extra")) {
            row.put(column, rs.getObject(column));
          }
          rows.add(row);
        }
      }
    }
    return rows;
  }

  private static Map<String, Object> table(List<Map<String, Object>> plan, String alias) {
    return plan.stream().filter(row -> alias.equals(row.get("table"))).findFirst().orElseThrow();
  }

  private static Map<String, Object> derivedTable(List<Map<String, Object>> plan, String alias) {
    return plan.stream()
        .filter(row -> "DERIVED".equals(row.get("select_type")) && alias.equals(row.get("table")))
        .findFirst()
        .orElseThrow();
  }

  private static Map<String, Object> primaryTable(List<Map<String, Object>> plan, String alias) {
    return plan.stream()
        .filter(row -> "PRIMARY".equals(row.get("select_type")) && alias.equals(row.get("table")))
        .findFirst()
        .orElseThrow();
  }

  private static Connection connect() throws SQLException {
    return DriverManager.getConnection(perfUrl, dbUsername(), dbPassword());
  }
}
