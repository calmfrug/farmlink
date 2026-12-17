package com.farmlink.job;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.common.search.LikeEscaper;
import com.farmlink.job.dto.JobSearchRequest;
import com.farmlink.support.IntegrationTestBase;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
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

    assertThat(table(plan, "j").get("key"))
        .as(plan.toString())
        .isEqualTo("idx_job_post_status_created");
  }

  @Test
  @DisplayName(
      "1만 건 시드에서 기본 건수 쿼리는 job_post를 status 인덱스로 읽어 가려진 공고를 거르고 작성자를 기본키로 붙인다 (ADR-036, E-33)")
  void defaultCountReadsIndexesOnly() throws SQLException {
    assertJobPostCoveringJoin(explain("countSearch", params(null, null, null)));
  }

  @Test
  @DisplayName(
      "1만 건 시드에서 로그인 사용자의 기본 건수 쿼리도 차단 서브쿼리와 함께 job_post를 status 인덱스로 읽어 가려진 공고를 거르고 작성자를 기본키로 붙인다 (ADR-036, E-33)")
  void defaultCountWithViewerReadsIndexesOnly() throws SQLException {
    Map<String, Object> params = params(null, null, null);
    params.put("viewerId", VIEWER_ID);

    assertJobPostCoveringJoin(explain("countSearch", params));
  }

  private static void assertJobPostCoveringJoin(List<Map<String, Object>> plan) {
    assertThat(table(plan, "j"))
        .as(plan.toString())
        .containsEntry("type", "ref")
        .containsEntry("key", "idx_job_post_status_created")
        .containsEntry("Extra", "Using where");
    assertThat(table(plan, "m"))
        .as(plan.toString())
        .containsEntry("type", "eq_ref")
        .containsEntry("key", "PRIMARY");
  }

  @Test
  @DisplayName(
      "[JOB-08] 1만 건 시드에서 기준 위치·기본 반경 목록·건수 쿼리의 j 행은 (status, latitude, longitude) 인덱스의 range다")
  void radiusQueriesUseLocationIndexRange() throws SQLException {
    Map<String, Object> list = listParams(null, null, null);
    list.put("location", location());
    Map<String, Object> count = params(null, null, null);
    count.put("location", location());

    for (List<Map<String, Object>> plan :
        List.of(explain("search", list), explain("countSearch", count))) {
      assertThat(table(plan, "j"))
          .as(plan.toString())
          .containsEntry("type", "range")
          .containsEntry("key", "idx_job_post_status_location");
    }
  }

  @Test
  @DisplayName("[JOB-08] 1만 건 시드에서 distanceAsc 목록 쿼리의 j 행도 위치 인덱스의 range다")
  void distanceAscListUsesLocationIndexRange() throws SQLException {
    Map<String, Object> list = listParams(null, null, null);
    list.put("location", location());
    list.put("orderBy", "distance_m ASC, j.id DESC");

    List<Map<String, Object>> plan = explain("search", list);

    assertThat(table(plan, "j"))
        .as(plan.toString())
        .containsEntry("type", "range")
        .containsEntry("key", "idx_job_post_status_location");
  }

  @Test
  @DisplayName("1만 건 시드에서 지역+기간 목록 쿼리는 지역 + 기간 조건 인덱스를 쓴다")
  void regionPeriodListUsesRegionIndex() throws SQLException {
    List<Map<String, Object>> plan =
        explain("search", listParams(REGION, today, today.plusDays(14)));

    assertThat(table(plan, "j").get("key"))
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
      assertThat(table(listPlan, "j").get("key"))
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
      "[JOB-03] 1만 건 시드에서 FULLTEXT 검색어의 목록·건수 쿼리는 title·content의 j 행과 all의 UNION 공고 행이 각 FULLTEXT 인덱스의 fulltext다")
  void fulltextKeywordQueriesUseFulltextIndex() throws SQLException {
    for (String searchType : List.of("all", "title", "content")) {
      String keyword = searchType.equals("title") ? "공고" : "일손";
      for (List<Map<String, Object>> plan :
          List.of(
              explain("search", keywordListParams(keyword, searchType)),
              explain("countSearch", keywordCountParams(keyword, searchType)))) {
        Map<String, Object> row = fulltextRow(plan, searchType);
        assertThat(row)
            .as(plan.toString())
            .containsEntry("type", "fulltext")
            .containsEntry(
                "key",
                switch (searchType) {
                  case "all" -> "ft_job_post_all";
                  case "title" -> "ft_job_post_title";
                  default -> "ft_job_post_content";
                });
      }
    }
  }

  @Test
  @DisplayName("[JOB-03] 1만 건 시드에서 1자·영문·%가 든 검색어는 status 인덱스로 읽는 LIKE 계획이고 fulltext 행이 없다")
  void likeKeywordQueriesDoNotUseFulltext() throws SQLException {
    for (String keyword : List.of("소", "to", "세%")) {
      assertThat(fulltextPhrase(keyword)).as(keyword).isNull();
      for (String searchType : List.of("all", "title", "content")) {
        for (List<Map<String, Object>> plan :
            List.of(
                explain("search", keywordListParams(keyword, searchType)),
                explain("countSearch", keywordCountParams(keyword, searchType)))) {
          assertThat((String) table(plan, "j").get("key"))
              .as(plan.toString())
              .startsWith("idx_job_post_status_");
          assertThat(plan).as(plan.toString()).noneMatch(row -> "fulltext".equals(row.get("type")));
        }
      }
    }
  }

  @Test
  @DisplayName("[JOB-03] 1만 건 시드에서 같은 검색어의 FULLTEXT 건수와 LIKE 건수는 같고 0보다 크다")
  void fulltextAndLikeCountsMatch() throws SQLException {
    Map<String, List<String>> keywords =
        Map.of(
            "all", List.of("일손", "수확", "드론방제"),
            "title", List.of("공고", "급구"),
            "content", List.of("일손", "수확", "드론방제"));
    for (String searchType : List.of("all", "title", "content")) {
      for (String keyword : keywords.get(searchType)) {
        long fulltextCount = countSearch(keyword, searchType, fulltextPhrase(keyword));
        long likeCount = countSearch(keyword, searchType, null);

        assertThat(fulltextCount).as(searchType + " " + keyword).isGreaterThan(0);
        assertThat(fulltextCount).as(searchType + " " + keyword).isEqualTo(likeCount);
      }
    }
  }

  private static Map<String, Object> fulltextRow(
      List<Map<String, Object>> plan, String searchType) {
    String table = searchType.equals("all") ? "job_post" : "j";
    return plan.stream()
        .filter(row -> table.equals(row.get("table")))
        .findFirst()
        .orElseThrow(() -> new AssertionError(plan.toString()));
  }

  private static String fulltextPhrase(String keyword) {
    return new JobSearchRequest(
            keyword, null, null, null, null, null, null, null, null, null, null, null)
        .fulltextPhrase();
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
    params.put("fulltextPhrase", fulltextPhrase(keyword));
    params.put("searchType", searchType);
  }

  private long countSearch(String keyword, String searchType, String fulltextPhrase)
      throws SQLException {
    Map<String, Object> params = keywordCountParams(keyword, searchType);
    params.put("fulltextPhrase", fulltextPhrase);
    BoundSql bound =
        sqlSessionFactory
            .getConfiguration()
            .getMappedStatement("com.farmlink.job.mapper.JobMapper.countSearch")
            .getBoundSql(params);
    return queryCount(bound, params);
  }

  private long queryCount(BoundSql bound, Map<String, Object> params) throws SQLException {
    try (Connection connection = connect();
        PreparedStatement ps = connection.prepareStatement(bound.getSql())) {
      bind(ps, bound, params);
      try (ResultSet rs = ps.executeQuery()) {
        rs.next();
        return rs.getLong(1);
      }
    }
  }

  private void bind(PreparedStatement ps, BoundSql bound, Map<String, Object> params)
      throws SQLException {
    List<ParameterMapping> mappings = bound.getParameterMappings();
    for (int i = 0; i < mappings.size(); i++) {
      String property = mappings.get(i).getProperty();
      ps.setObject(
          i + 1,
          bound.hasAdditionalParameter(property)
              ? bound.getAdditionalParameter(property)
              : sqlSessionFactory.getConfiguration().newMetaObject(params).getValue(property));
    }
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
    return params;
  }

  private static Map<String, Object> listParams(
      String regionCode, LocalDate dateFrom, LocalDate dateTo) {
    Map<String, Object> params = params(regionCode, dateFrom, dateTo);
    params.put("orderBy", "j.created_at DESC, j.id DESC");
    params.put("today", today);
    params.put("limit", 20);
    params.put("offset", 0L);
    return params;
  }

  private List<Map<String, Object>> explain(String statement, Map<String, Object> params)
      throws SQLException {
    BoundSql bound =
        sqlSessionFactory
            .getConfiguration()
            .getMappedStatement("com.farmlink.job.mapper.JobMapper." + statement)
            .getBoundSql(params);
    List<Map<String, Object>> rows = new ArrayList<>();
    try (Connection connection = connect();
        PreparedStatement ps = connection.prepareStatement("EXPLAIN " + bound.getSql())) {
      bind(ps, bound, params);
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          Map<String, Object> row = new LinkedHashMap<>();
          for (String column : List.of("table", "type", "key", "rows", "Extra")) {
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

  private static Connection connect() throws SQLException {
    return DriverManager.getConnection(perfUrl, dbUsername(), dbPassword());
  }
}
