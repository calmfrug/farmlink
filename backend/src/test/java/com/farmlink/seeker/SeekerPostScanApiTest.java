package com.farmlink.seeker;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.seeker.domain.SeekerPostCursor;
import com.farmlink.support.MapperQuery;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SeekerPostFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import com.jayway.jsonpath.JsonPath;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class SeekerPostScanApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-03-10T03:00:00Z");
  private static final LocalDate TODAY = LocalDate.of(2031, 3, 10);
  private static final LocalDateTime CREATED = LocalDateTime.of(2031, 3, 1, 9, 0);
  private static final int SCAN_MAX = 20_000;

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired SqlSessionFactory sqlSessionFactory;

  private MockHttpSession viewer;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
    MemberFixture.insert(jdbc, passwordEncoder, "viewer@farm.com", "USER", "ACTIVE");
    viewer = login();
  }

  @Test
  @DisplayName("[SEK-02] 검색어는 한 번에 최신순으로 구직 글 20,000건까지 살피고, 커서로 이으면 경계 앞뒤의 맞는 글이 한 번씩 온다")
  void keywordScanStopsAndContinues() throws Exception {
    long last = matching(seed("last", CREATED.minusDays(1)));
    fillers();
    long first = matching(seed("first", CREATED.plusDays(1)));
    List<Long> boundary =
        jdbc.queryForList(
            "SELECT id FROM seeker_post WHERE created_at = ? ORDER BY id DESC LIMIT 2 OFFSET ?",
            Long.class,
            CREATED,
            SCAN_MAX - 2);
    boundary.forEach(this::matching);

    String firstPage = body(search());
    String secondPage = body(search().param("cursor", nextCursor(firstPage)));

    assertThat(ids(firstPage)).containsExactly((int) first, boundary.get(0).intValue());
    assertThat(ids(secondPage)).containsExactly(boundary.get(1).intValue(), (int) last);
    assertThat(nextCursor(secondPage)).isNull();
  }

  @ParameterizedTest
  @CsvSource({
    "regionCode, 11",
    "workTypeCode, WEEDING",
    "dateFrom, 2031-04-20",
    "dateTo, 2031-03-11",
    "maxWage, 50000",
    "wageType, HOURLY",
    "availableOn, 2031-04-20"
  })
  @DisplayName("[SEK-02] 검색어 없이 필터만 있어도 20,000건까지만 살피고, 빈 목록과 함께 온 커서로 이으면 그 뒤의 맞는 글이 온다")
  void filterScanStopsAndContinues(String filter, String value) throws Exception {
    LocalDate date = "dateTo".equals(filter) ? TODAY.plusDays(1) : LocalDate.of(2031, 4, 20);
    long last =
        SeekerPostFixture.insert(
            jdbc,
            MemberFixture.insertCounterpart(jdbc, "last@farm.com"),
            "OPEN",
            CREATED.minusDays(1),
            List.of(date),
            "11",
            "WEEDING",
            50000);
    if ("wageType".equals(filter)) {
      jdbc.update("UPDATE seeker_post SET desired_wage_type = 'HOURLY' WHERE id = ?", last);
    }
    fillers();

    String firstPage = body(get("/api/seeker-posts").param(filter, value));
    String secondPage =
        body(get("/api/seeker-posts").param(filter, value).param("cursor", nextCursor(firstPage)));

    assertThat(ids(firstPage)).isEmpty();
    assertThat(ids(secondPage)).containsExactly((int) last);
    assertThat(nextCursor(secondPage)).isNull();
  }

  @Test
  @DisplayName("[SEK-02] 날짜가 모두 지난 글도 20,000건에 세고, 살핀 끝이 지난 글이어도 커서로 이으면 그 뒤의 맞는 글이 온다")
  void expiredPostsCountTowardScan() throws Exception {
    long last = matching(seed("last", CREATED.minusDays(1)));
    fillers();
    expire(CREATED);

    String firstPage = body(search());
    String secondPage = body(search().param("cursor", nextCursor(firstPage)));

    assertThat(ids(firstPage)).isEmpty();
    assertThat(ids(secondPage)).containsExactly((int) last);
    assertThat(nextCursor(secondPage)).isNull();
  }

  @Test
  @DisplayName("[SEK-02] 조건이 없으면 끝을 두지 않아 지난 글 20,000건 뒤의 글이 첫 쪽에 온다")
  void listWithoutConditionIsNotBounded() throws Exception {
    long last = seed("last", CREATED.minusDays(1));
    fillers();
    expire(CREATED);

    String firstPage = body(get("/api/seeker-posts"));

    assertThat(ids(firstPage)).containsExactly((int) last);
    assertThat(nextCursor(firstPage)).isNull();
  }

  @Test
  @DisplayName("[SEK-02] 남은 구직 글이 정확히 20,000건이면 모두 살핀 것이라 nextCursor는 null이다")
  void exactScanMaxHasNoNextPage() throws Exception {
    fillers();

    String firstPage = body(search());

    assertThat(ids(firstPage)).isEmpty();
    assertThat(nextCursor(firstPage)).isNull();
  }

  @Test
  @DisplayName("[SEK-02] 맞는 글이 없는 검색어가 읽는 행은 살필 끝까지로 묶이고, 날짜가 지난 글은 인덱스에서 걸러 읽지 않는다")
  void scanReadsWithinLimit() throws SQLException {
    fillers();
    Map<String, Object> params = new HashMap<>();
    params.put("keyword", "없는낱말");
    params.put("searchType", "all");
    params.put("today", TODAY);
    params.put("limit", 21);
    MapperQuery query =
        MapperQuery.of(
            sqlSessionFactory, "com.farmlink.seeker.mapper.SeekerPostMapper.search", params);
    params.put("scanEnd", nthCursor(5_000));
    MapperQuery bounded =
        MapperQuery.of(
            sqlSessionFactory, "com.farmlink.seeker.mapper.SeekerPostMapper.search", params);

    assertThat(rowsRead(query)).isGreaterThan(SCAN_MAX);
    assertThat(rowsRead(bounded)).isBetween(5_000L, 15_000L);
    jdbc.update(
        "UPDATE seeker_post SET last_available_date = ?, first_available_date = ?",
        TODAY.minusDays(1),
        TODAY.minusDays(1));
    assertThat(rowsRead(bounded)).isLessThan(100);
  }

  @Test
  @DisplayName("[SEK-02] 맞는 글이 없는 wageType 검색이 읽는 행은 살필 끝까지로 묶인다")
  void wageTypeScanReadsWithinLimit() throws SQLException {
    fillers();
    Map<String, Object> params = new HashMap<>();
    params.put("wageType", "HOURLY");
    params.put("today", TODAY);
    params.put("limit", 21);
    params.put("scanEnd", nthCursor(5_000));
    MapperQuery bounded =
        MapperQuery.of(
            sqlSessionFactory, "com.farmlink.seeker.mapper.SeekerPostMapper.search", params);

    assertThat(rowsRead(bounded)).isBetween(5_000L, 15_000L);
  }

  @Test
  @DisplayName("[SEK-02] 맞는 글이 없는 availableOn 검색이 읽는 행은 살필 끝까지로 묶이고, 겹친 날짜는 그 쪽의 글만 읽는다")
  void availableOnScanReadsWithinLimit() throws SQLException {
    fillers();
    Map<String, Object> params = new HashMap<>();
    params.put("availableOn", List.of(TODAY.plusDays(1), TODAY.plusDays(2)));
    params.put("today", TODAY);
    params.put("limit", 21);
    params.put("scanEnd", nthCursor(5_000));
    MapperQuery bounded =
        MapperQuery.of(
            sqlSessionFactory, "com.farmlink.seeker.mapper.SeekerPostMapper.search", params);
    params.put("availableOn", List.of(TODAY.plusDays(20)));
    params.put("ids", List.of(nthCursor(1).id(), nthCursor(2).id()));
    MapperQuery matched =
        MapperQuery.of(
            sqlSessionFactory,
            "com.farmlink.seeker.mapper.SeekerPostMapper.findMatchedDates",
            params);

    assertThat(rowsRead(bounded)).isBetween(5_000L, 30_000L);
    assertThat(rowsRead(matched)).isBetween(1L, 8L);
  }

  private void expire(LocalDateTime createdAt) {
    jdbc.update(
        "UPDATE seeker_post SET first_available_date = ?, last_available_date = ?"
            + " WHERE created_at = ?",
        TODAY.minusDays(1),
        TODAY.minusDays(1),
        createdAt);
  }

  private SeekerPostCursor nthCursor(int n) {
    long id =
        jdbc.queryForObject(
            "SELECT id FROM seeker_post ORDER BY created_at DESC, id DESC LIMIT 1 OFFSET ?",
            Long.class,
            n - 1);
    return new SeekerPostCursor(CREATED, id);
  }

  private long rowsRead(MapperQuery query) throws SQLException {
    Connection connection = DataSourceUtils.getConnection(jdbc.getDataSource());
    return query.rowsRead(connection);
  }

  private long seed(String name, LocalDateTime createdAt) {
    long memberId = MemberFixture.insertCounterpart(jdbc, name + "@farm.com");
    return SeekerPostFixture.insert(jdbc, memberId, "OPEN", createdAt, List.of(TODAY.plusDays(20)));
  }

  private long matching(long id) {
    jdbc.update("UPDATE seeker_post SET title = '샤인머스캣 수확' WHERE id = ?", id);
    return id;
  }

  private void fillers() {
    MemberFixture.insertMany(jdbc, "filler", SCAN_MAX, "ACTIVE");
    jdbc.update(
        "INSERT INTO seeker_post (member_id, title, region_code, work_type_code, desired_wage,"
            + " first_available_date, last_available_date, status, created_at, updated_at)"
            + " SELECT id, '일할 수 있어요', '47', 'HARVEST', 120000, ?, ?, 'OPEN', ?, ? FROM member"
            + " WHERE email LIKE 'filler%'",
        TODAY.plusDays(20), TODAY.plusDays(20), CREATED, CREATED);
    jdbc.update(
        "INSERT INTO seeker_post_date (seeker_post_id, available_date)"
            + " SELECT id, last_available_date FROM seeker_post WHERE created_at = ?",
        CREATED);
  }

  private String body(MockHttpServletRequestBuilder request) throws Exception {
    return mockMvc
        .perform(request.session(viewer))
        .andExpect(status().isOk())
        .andReturn()
        .getResponse()
        .getContentAsString();
  }

  private static MockHttpServletRequestBuilder search() {
    return get("/api/seeker-posts").param("keyword", "샤인");
  }

  private static List<Integer> ids(String body) {
    return JsonPath.read(body, "$.content[*].id");
  }

  private static String nextCursor(String body) {
    return JsonPath.read(body, "$.nextCursor");
  }

  private MockHttpSession login() throws Exception {
    return (MockHttpSession)
        mockMvc
            .perform(
                withToken(post("/api/auth/login"))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        "{\"email\":\"viewer@farm.com\",\"password\":\"%s\"}".formatted(PASSWORD)))
            .andExpect(status().isOk())
            .andReturn()
            .getRequest()
            .getSession(false);
  }
}
