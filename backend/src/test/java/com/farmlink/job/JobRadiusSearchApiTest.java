package com.farmlink.job;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.BlockFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class JobRadiusSearchApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final double BASE_LAT = 37.5;
  private static final double BASE_LNG = 127.0;
  private static final double EARTH_RADIUS_KM = 6370.986;
  private static final double KM_PER_DEGREE = Math.PI * EARTH_RADIUS_KM / 180.0;
  private static final String TYPE_MISMATCH = "형식이 맞지 않습니다. 값을 확인하세요.";
  private static final String REQUIRED = "필수 항목입니다. 값을 입력하거나 고르세요.";
  private static final String LAT_MESSAGE = "위도는 33.0~38.7 사이로 입력하세요.";
  private static final String LNG_MESSAGE = "경도는 124.5~132.0 사이로 입력하세요.";
  private static final String RADIUS_MESSAGE = "반경은 1, 3, 5, 10, 20, 50km 중에서 고르세요.";
  private static final String SORT_MESSAGE = "가까운순은 기준 위치가 있을 때만 쓸 수 있습니다.";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long posterId;
  private LocalDate D;
  private int hour;
  private boolean committed;

  @BeforeEach
  void setUp() {
    doReturn(NOW).when(clock).instant();
    D = LocalDate.now(clock);
    posterId = MemberFixture.insert(jdbc, encoder, "poster@farm.com", "USER", "ACTIVE");
    hour = 0;
  }

  @AfterEach
  void cleanUpCommittedRows() {
    if (!committed) {
      return;
    }
    jdbc.update("DELETE FROM member_block");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update(
        "DELETE FROM member WHERE email IN"
            + " ('poster@farm.com', 'sus@farm.com', 'blk@farm.com', 'viewer@farm.com',"
            + " 'admin@farm.com')");
  }

  @ParameterizedTest
  @CsvSource({"1, 0", "-1, 0", "0, 1", "0, -1"})
  @DisplayName("[JOB-08] 반경 10km에서 90% 거리의 공고는 오고 110% 거리의 공고는 동서남북 어느 방향이든 오지 않는다")
  void radiusKeepsInsideAndDropsOutsideInEveryDirection(int north, int east) throws Exception {
    long inside = at(posterId, "OPEN", offset(9.0 * north, 9.0 * east));
    at(posterId, "OPEN", offset(11.0 * north, 11.0 * east));

    radius(10)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) inside)));
  }

  @Test
  @DisplayName("[JOB-08] 경계 상자 모서리 안이지만 원 밖인 대각선 공고는 오지 않는다")
  void radiusDropsBoundingBoxCorner() throws Exception {
    at(posterId, "OPEN", BASE_LAT + 0.09, BASE_LNG + 0.11);
    long inside = at(posterId, "OPEN", offset(5.0, 5.0));

    radius(10)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id").value(contains((int) inside)));
  }

  @Test
  @DisplayName("[JOB-08] 기준 위치로 검색하면 distanceKm는 독립 계산한 거리와 0.1km 안에서 같고 소수 첫째 자리다")
  void distanceKmMatchesIndependentDistance() throws Exception {
    double[] point = offset(3.0, 4.0);
    at(posterId, "OPEN", point);
    double expected = haversineKm(BASE_LAT, BASE_LNG, point[0], point[1]);

    String body =
        radius(10).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    double distance =
        com.jayway.jsonpath.JsonPath.<Number>read(body, "$.content[0].distanceKm").doubleValue();

    assertThat(distance).isCloseTo(expected, org.assertj.core.data.Offset.offset(0.1));
    assertThat(Math.round(distance * 10) / 10.0).isEqualTo(distance);
  }

  @Test
  @DisplayName("[JOB-08] 기준 위치 없는 검색의 distanceKm는 null이다")
  void distanceKmIsNullWithoutBasePoint() throws Exception {
    at(posterId, "OPEN", offset(3.0, 4.0));

    mockMvc
        .perform(get("/api/jobs"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].distanceKm").doesNotExist());
  }

  @Test
  @DisplayName("[JOB-08] 좌표가 NULL인 OPEN 공고는 반경 검색에 없고 반경 없이 검색하면 있다")
  void nullCoordinatesAreOnlyInPlainSearch() throws Exception {
    long located = at(posterId, "OPEN", offset(1.0, 1.0));
    long unlocated = job(posterId, "OPEN");

    radius(10)
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) located)));
    mockMvc
        .perform(get("/api/jobs"))
        .andExpect(
            jsonPath("$.content[*].id").value(containsInAnyOrder((int) located, (int) unlocated)));
  }

  @Test
  @Transactional(propagation = Propagation.NOT_SUPPORTED)
  @DisplayName("[JOB-03] 반경과 지역·작물·작업 종류·기간·최소 일당·검색어를 함께 주면 모두 만족하는 공고만 온다")
  void radiusCombinesWithOtherFilters() throws Exception {
    committed = true;
    long match = at(posterId, "OPEN", offset(1.0, 1.0));
    String[] updates = {
      "region_code = '11'",
      "crop_code = 'VEGETABLE'",
      "work_type_code = 'PRUNING'",
      "last_work_date = DATE '2020-01-01', first_work_date = DATE '2020-01-01'",
      "daily_wage = 50000",
      "title = '배 전정 일손'"
    };
    for (String update : updates) {
      jdbc.update(
          "UPDATE job_post SET " + update + " WHERE id = ?",
          at(posterId, "OPEN", offset(1.0, 1.0)));
    }

    mockMvc
        .perform(
            get("/api/jobs")
                .param("lat", "37.5")
                .param("lng", "127.0")
                .param("radiusKm", "10")
                .param("regionCode", "47")
                .param("cropCode", "FRUIT")
                .param("workTypeCode", "HARVEST")
                .param("dateFrom", D.toString())
                .param("dateTo", D.toString())
                .param("minWage", "100000")
                .param("keyword", "사과"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) match)));
  }

  @Test
  @DisplayName("[JOB-03] 반경 안의 정지된 구인자와 차단 관계 구인자의 공고는 로그인한 검색에 없다")
  void radiusHidesSuspendedAndBlockedPosters() throws Exception {
    long visible = at(posterId, "OPEN", offset(1.0, 1.0));
    long suspended = MemberFixture.insert(jdbc, encoder, "sus@farm.com", "USER", "SUSPENDED");
    at(suspended, "OPEN", offset(1.0, 1.0));
    long blocked = MemberFixture.insert(jdbc, encoder, "blk@farm.com", "USER", "ACTIVE");
    at(blocked, "OPEN", offset(1.0, 1.0));
    long viewer = MemberFixture.insert(jdbc, encoder, "viewer@farm.com", "USER", "ACTIVE");
    long admin = MemberFixture.insert(jdbc, encoder, "admin@farm.com", "ADMIN", "ACTIVE");
    BlockFixture.active(jdbc, viewer, blocked, admin);

    mockMvc
        .perform(withBase(get("/api/jobs"), 10).session(login("viewer@farm.com")))
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) visible)));
  }

  @Test
  @DisplayName("[JOB-08] 반경 안의 HIDDEN·CLOSED·CANCELED 공고는 오지 않는다")
  void radiusReturnsOnlyOpen() throws Exception {
    long open = at(posterId, "OPEN", offset(1.0, 1.0));
    at(posterId, "HIDDEN", offset(1.0, 1.0));
    at(posterId, "CLOSED", offset(1.0, 1.0));
    at(posterId, "CANCELED", offset(1.0, 1.0));

    radius(10).andExpect(jsonPath("$.content[*].id").value(contains((int) open)));
  }

  @Test
  @DisplayName(
      "[JOB-08] 반경 안의 공고가 페이지 크기보다 많으면 둘째 쪽 totalElements는 반경 안 건수이고 쪽 사이에 겹치거나 빠지는 공고가 없다")
  void radiusPagesWithoutOverlap() throws Exception {
    List<Long> inside = new ArrayList<>();
    for (int i = 0; i < 5; i++) {
      inside.add(at(posterId, "OPEN", offset(1.0 + i, 0)));
    }
    at(posterId, "OPEN", offset(30.0, 0));

    List<Integer> seen = new ArrayList<>();
    for (int page = 0; page < 3; page++) {
      String body =
          mockMvc
              .perform(withBase(get("/api/jobs"), 10).param("size", "2").param("page", "" + page))
              .andExpect(jsonPath("$.totalElements").value(5))
              .andReturn()
              .getResponse()
              .getContentAsString();
      seen.addAll(com.jayway.jsonpath.JsonPath.<List<Integer>>read(body, "$.content[*].id"));
    }

    assertThat(seen)
        .containsExactlyInAnyOrderElementsOf(inside.stream().map(Long::intValue).toList());
  }

  @Test
  @DisplayName("[JOB-08] sort=distanceAsc는 가까운 순이고 같은 거리끼리는 id가 큰 쪽이 먼저다")
  void distanceAscOrdersByDistanceThenIdDesc() throws Exception {
    long far = at(posterId, "OPEN", offset(8.0, 0));
    long tieFirst = at(posterId, "OPEN", offset(0, 4.0));
    long tieSecond = at(posterId, "OPEN", offset(0, 4.0));
    long near = at(posterId, "OPEN", offset(1.0, 0));

    mockMvc
        .perform(withBase(get("/api/jobs"), 10).param("sort", "distanceAsc"))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath("$.content[*].id")
                .value(contains((int) near, (int) tieSecond, (int) tieFirst, (int) far)));
  }

  @Test
  @DisplayName("[JOB-08] 기준 위치가 있어도 sort를 주지 않으면 최신순이다")
  void defaultSortStaysLatest() throws Exception {
    long near = at(posterId, "OPEN", offset(1.0, 0));
    long far = at(posterId, "OPEN", offset(8.0, 0));

    radius(10).andExpect(jsonPath("$.content[*].id").value(contains((int) far, (int) near)));
  }

  @Test
  @DisplayName("[JOB-08] sort=distanceAsc인데 lat·lng가 없으면 400 INVALID_INPUT이고 field sort다")
  void distanceAscRequiresBasePoint() throws Exception {
    mockMvc
        .perform(get("/api/jobs").param("sort", "distanceAsc"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors.length()").value(1))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("sort"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(SORT_MESSAGE));
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "37.5|  |  |lng|" + REQUIRED,
        "   |127.0|  |lat|" + REQUIRED,
        "32.9|127.0|  |lat|" + LAT_MESSAGE,
        "38.8|127.0|  |lat|" + LAT_MESSAGE,
        "37.5|124.4|  |lng|" + LNG_MESSAGE,
        "37.5|132.1|  |lng|" + LNG_MESSAGE,
        "37.5|127.0|7|radiusKm|" + RADIUS_MESSAGE,
        "37.5|127.0|0|radiusKm|" + RADIUS_MESSAGE,
        "   |   |7|radiusKm|" + RADIUS_MESSAGE,
        "abc|127.0|  |lat|" + TYPE_MISMATCH,
        "37.5|abc|  |lng|" + TYPE_MISMATCH
      })
  @DisplayName("[JOB-08] 한쪽만 있거나 범위 밖이거나 목록 밖 반경이거나 숫자가 아닌 기준 위치는 400 INVALID_INPUT이고 field가 하나다")
  void invalidLocationIsRejected(
      String lat, String lng, String radiusKm, String field, String message) throws Exception {
    MockHttpServletRequestBuilder request = get("/api/jobs");
    if (lat != null) request.param("lat", lat);
    if (lng != null) request.param("lng", lng);
    if (radiusKm != null) request.param("radiusKm", radiusKm);

    mockMvc
        .perform(request)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors.length()").value(1))
        .andExpect(jsonPath("$.fieldErrors[0].field").value(field))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(message));
  }

  @Test
  @DisplayName("[JOB-08] lat·lng 없이 목록 안의 radiusKm만 주면 200이고 반경 없는 검색과 같은 결과다")
  void radiusWithoutBasePointIsIgnored() throws Exception {
    long near = at(posterId, "OPEN", offset(1.0, 0));
    long far = at(posterId, "OPEN", offset(80.0, 0));

    mockMvc
        .perform(get("/api/jobs").param("radiusKm", "5"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(2))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) far, (int) near)))
        .andExpect(jsonPath("$.content[0].distanceKm").doesNotExist());
  }

  @Test
  @DisplayName("[JOB-08] lat·lng만 있고 radiusKm가 없으면 기본 반경 10km로 거른다")
  void defaultRadiusIsTenKm() throws Exception {
    long inside = at(posterId, "OPEN", offset(9.0, 0));
    at(posterId, "OPEN", offset(11.0, 0));

    mockMvc
        .perform(get("/api/jobs").param("lat", "37.5").param("lng", "127.0"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id").value(contains((int) inside)));
  }

  @Test
  @DisplayName("[JOB-08] 비로그인으로 반경 검색하면 200이다")
  void radiusSearchIsPublic() throws Exception {
    radius(10).andExpect(status().isOk());
  }

  @Test
  @DisplayName("[JOB-08] GET /api/jobs/mine에 기준 위치를 붙여도 무시되고 distanceKm는 null이다")
  void mineIgnoresBasePoint() throws Exception {
    at(posterId, "OPEN", offset(1.0, 0));
    long far = at(posterId, "OPEN", offset(80.0, 0));

    mockMvc
        .perform(
            withBase(get("/api/jobs/mine"), 10)
                .param("sort", "distanceAsc")
                .session(login("poster@farm.com")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(2))
        .andExpect(jsonPath("$.content[0].id").value((int) far))
        .andExpect(jsonPath("$.content[0].distanceKm").doesNotExist());
  }

  private ResultActions radius(int radiusKm) throws Exception {
    return mockMvc.perform(withBase(get("/api/jobs"), radiusKm));
  }

  private static MockHttpServletRequestBuilder withBase(
      MockHttpServletRequestBuilder request, int radiusKm) {
    return request
        .param("lat", String.valueOf(BASE_LAT))
        .param("lng", String.valueOf(BASE_LNG))
        .param("radiusKm", String.valueOf(radiusKm));
  }

  private static double[] offset(double northKm, double eastKm) {
    return new double[] {
      BASE_LAT + northKm / KM_PER_DEGREE,
      BASE_LNG + eastKm / (KM_PER_DEGREE * Math.cos(Math.toRadians(BASE_LAT)))
    };
  }

  private static double haversineKm(double lat1, double lng1, double lat2, double lng2) {
    double dLat = Math.toRadians(lat2 - lat1);
    double dLng = Math.toRadians(lng2 - lng1);
    double sinLat = Math.sin(dLat / 2);
    double sinLng = Math.sin(dLng / 2);
    double cosLats = Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2));
    double a = sinLat * sinLat + cosLats * sinLng * sinLng;
    return 2 * EARTH_RADIUS_KM * Math.asin(Math.sqrt(a));
  }

  private long job(long owner, String status) {
    hour++;
    return JobFixture.insert(
        jdbc, owner, status, LocalDateTime.of(2031, 3, 1, hour, 0), List.of(D));
  }

  private long at(long owner, String status, double[] point) {
    return at(owner, status, point[0], point[1]);
  }

  private long at(long owner, String status, double lat, double lng) {
    long id = job(owner, status);
    jdbc.update(
        "UPDATE job_post SET latitude = ?, longitude = ? WHERE id = ?",
        Math.round(lat * 1e6) / 1e6,
        Math.round(lng * 1e6) / 1e6,
        id);
    return id;
  }

  private MockHttpSession login(String email) throws Exception {
    return (MockHttpSession)
        mockMvc
            .perform(
                withToken(post("/api/auth/login"))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, PASSWORD)))
            .andExpect(status().isOk())
            .andReturn()
            .getRequest()
            .getSession(false);
  }
}
