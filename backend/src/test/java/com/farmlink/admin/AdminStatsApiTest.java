package com.farmlink.admin;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.StatsFixture;
import java.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class AdminStatsApiTest extends IntegrationTestBase {

  private static final String REQUIRED = "필수 항목이에요. 값을 입력하거나 골라 주세요.";
  private static final String PERIOD_ORDER = "시작일이 종료일보다 늦어요. 기간을 다시 골라 주세요.";
  private static final String PERIOD_MAX = "기간은 최대 366일까지 고를 수 있어요.";
  private static final String DATE_RANGE = "선택할 수 없는 날짜예요. 날짜를 다시 골라 주세요.";
  private static final String UNSELECTABLE = "선택할 수 없는 값이에요. 목록에서 다시 골라 주세요.";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private MockHttpSession admin;

  @BeforeEach
  void setUp() throws Exception {
    jdbc.update("DELETE FROM daily_stat");
    MemberFixture.insert(jdbc, encoder, "sta-user@farm.com", "USER", "ACTIVE");
    MemberFixture.insert(jdbc, encoder, "sta-admin@farm.com", "ADMIN", "ACTIVE");
    admin = login("sta-admin@farm.com");
  }

  @Test
  @DisplayName("[ADM-02] 같은 달 두 날의 지역 47 행을 그 달 기간으로 조회하면 지역 47 행 하나에 공고·모집·수락·지원·정산 합이 온다")
  void sumsDaysOfSameMonth() throws Exception {
    stat("2026-11-03", "47", 2, 5, 3, 4, 100_000L);
    stat("2026-11-20", "47", 1, 3, 1, 2, 50_000L);

    mockMvc
        .perform(stats("2026-11-01", "2026-11-30"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(1))
        .andExpect(jsonPath("$[0].month").value("2026-11"))
        .andExpect(jsonPath("$[0].regionCode").value("47"))
        .andExpect(jsonPath("$[0].regionName").value("경북"))
        .andExpect(jsonPath("$[0].postedCount").value(3))
        .andExpect(jsonPath("$[0].headcountSum").value(8))
        .andExpect(jsonPath("$[0].acceptedCount").value(4))
        .andExpect(jsonPath("$[0].applicationCount").value(6))
        .andExpect(jsonPath("$[0].settlementAmount").value(150_000L));
  }

  @Test
  @DisplayName("[ADM-02] 11월과 12월에 걸친 행을 두 달을 덮는 기간으로 조회하면 month 2026-11, 2026-12 행으로 나뉜다")
  void splitsByMonth() throws Exception {
    stat("2026-11-30", "47", 1, 2, 1, 1, 10_000L);
    stat("2026-12-01", "47", 3, 4, 2, 5, 20_000L);

    mockMvc
        .perform(stats("2026-11-01", "2026-12-31"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(2))
        .andExpect(jsonPath("$[0].month").value("2026-11"))
        .andExpect(jsonPath("$[0].postedCount").value(1))
        .andExpect(jsonPath("$[0].settlementAmount").value(10_000L))
        .andExpect(jsonPath("$[1].month").value("2026-12"))
        .andExpect(jsonPath("$[1].postedCount").value(3))
        .andExpect(jsonPath("$[1].settlementAmount").value(20_000L));
  }

  @ParameterizedTest
  @CsvSource({"1, 3, 33.3", "2, 3, 66.7", "0, 0, 0.0"})
  @DisplayName(
      "[ADM-02] (E-09) 기간 합계 accepted 1·headcount 3이면 33.3, 2·3이면 66.7, headcount 0이면 0.0이다")
  void matchRateOfPeriodSum(int accepted, int headcount, double expected) throws Exception {
    stat("2026-11-03", "47", 1, headcount, accepted, 0, 0L);

    mockMvc
        .perform(stats("2026-11-01", "2026-11-30"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(1))
        .andExpect(jsonPath("$[0].acceptedCount").value(accepted))
        .andExpect(jsonPath("$[0].headcountSum").value(headcount))
        .andExpect(jsonPath("$[0].matchRate").value(expected));
  }

  @Test
  @DisplayName("[ADM-02] (E-09) 두 날의 합계 accepted 1, headcount 3이면 날마다가 아니라 기간 합계로 33.3이다")
  void matchRateUsesSumAcrossDays() throws Exception {
    stat("2026-11-03", "47", 1, 1, 1, 0, 0L);
    stat("2026-11-04", "47", 1, 2, 0, 0, 0L);

    mockMvc
        .perform(stats("2026-11-01", "2026-11-30"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(1))
        .andExpect(jsonPath("$[0].matchRate").value(33.3));
  }

  @Test
  @DisplayName("[ADM-02] stat_date가 from - 1, from, to, to + 1인 행이 있으면 from과 to 행만 합친다")
  void includesOnlyFromAndTo() throws Exception {
    stat("2026-11-09", "47", 1000, 0, 0, 0, 0L);
    stat("2026-11-10", "47", 1, 0, 0, 0, 0L);
    stat("2026-11-20", "47", 10, 0, 0, 0, 0L);
    stat("2026-11-21", "47", 100, 0, 0, 0, 0L);

    mockMvc
        .perform(stats("2026-11-10", "2026-11-20"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(1))
        .andExpect(jsonPath("$[0].postedCount").value(11));
  }

  @Test
  @DisplayName("[ADM-02] 지역 47과 48의 행이 있을 때 regionCode=47로 조회하면 47 행만 온다")
  void filtersByRegion() throws Exception {
    stat("2026-11-03", "47", 1, 0, 0, 0, 0L);
    stat("2026-11-03", "48", 2, 0, 0, 0, 0L);

    mockMvc
        .perform(stats("2026-11-01", "2026-11-30").param("regionCode", "47"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(1))
        .andExpect(jsonPath("$[0].regionCode").value("47"))
        .andExpect(jsonPath("$[0].postedCount").value(1));
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "  "})
  @DisplayName("[ADM-02] 지역 47과 48의 행이 있을 때 regionCode가 빈 값이거나 공백만이면 값 없음과 같아 200으로 두 지역 행이 모두 온다")
  void blankRegionMeansNoFilter(String regionCode) throws Exception {
    stat("2026-11-03", "47", 1, 0, 0, 0, 0L);
    stat("2026-11-03", "48", 2, 0, 0, 0, 0L);

    mockMvc
        .perform(stats("2026-11-01", "2026-11-30").param("regionCode", regionCode))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(2))
        .andExpect(jsonPath("$[*].regionCode").value(containsInAnyOrder("47", "48")));
  }

  @Test
  @DisplayName("[ADM-02] use_yn = N인 지역의 행은 regionCode 없이 조회하면 오고 regionName이 코드 이름으로 채워진다")
  void inactiveRegionRowHasName() throws Exception {
    jdbc.update("UPDATE common_code SET use_yn = 'N' WHERE group_code = 'REGION' AND code = '48'");
    stat("2026-11-03", "48", 2, 0, 0, 0, 0L);

    mockMvc
        .perform(stats("2026-11-01", "2026-11-30"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(1))
        .andExpect(jsonPath("$[0].regionCode").value("48"))
        .andExpect(jsonPath("$[0].regionName").value("경남"))
        .andExpect(jsonPath("$[0].postedCount").value(2));
  }

  @Test
  @DisplayName("[ADM-02] from > to이면 400 INVALID_INPUT(field to)이다")
  void fromAfterToIsInvalid() throws Exception {
    mockMvc
        .perform(stats("2026-11-02", "2026-11-01"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors.length()").value(1))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("to"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(PERIOD_ORDER));
  }

  @Test
  @DisplayName("[ADM-02] 양 끝 포함 일수가 통계 최대 기간 366일과 같으면 200이다 (D70)")
  void maxPeriodIsOk() throws Exception {
    stat("2027-01-01", "47", 1, 0, 0, 0, 0L);

    mockMvc
        .perform(stats("2026-01-01", "2027-01-01"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(1))
        .andExpect(jsonPath("$[0].month").value("2027-01"));
  }

  @Test
  @DisplayName("[ADM-02] 양 끝 포함 일수가 통계 최대 기간보다 하루 긴 367일이면 400 INVALID_INPUT(field to)이다 (D70)")
  void longerThanMaxPeriodIsInvalid() throws Exception {
    mockMvc
        .perform(stats("2026-01-01", "2027-01-02"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors.length()").value(1))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("to"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(PERIOD_MAX));
  }

  @Test
  @DisplayName("[ADM-02] from·to가 모두 MySQL DATE 범위 밖이면 400 INVALID_INPUT(field from)이다")
  void outOfDateRangeIsInvalid() throws Exception {
    mockMvc
        .perform(stats("0999-12-31", "0999-12-31"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors.length()").value(1))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("from"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(DATE_RANGE));
  }

  @ParameterizedTest
  @ValueSource(strings = {"99", "48"})
  @DisplayName(
      "[ADM-02] 없는 regionCode 99와 use_yn = N인 regionCode 48로 조회하면 각각 400 INVALID_INPUT(field regionCode)이다 (D70)")
  void unknownOrInactiveRegionIsInvalid(String regionCode) throws Exception {
    jdbc.update("UPDATE common_code SET use_yn = 'N' WHERE group_code = 'REGION' AND code = '48'");

    mockMvc
        .perform(stats("2026-11-01", "2026-11-30").param("regionCode", regionCode))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors.length()").value(1))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("regionCode"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(UNSELECTABLE));
  }

  @Test
  @DisplayName(
      "[ADM-02] 11월·12월과 sort_order가 다른 두 지역(강원 10, 충북 11)의 행은 2026-11의 강원·충북, 2026-12의 강원·충북 순서다 (D70)")
  void ordersByMonthThenSortOrder() throws Exception {
    stat("2026-12-05", "43", 4, 0, 0, 0, 0L);
    stat("2026-12-05", "51", 3, 0, 0, 0, 0L);
    stat("2026-11-05", "43", 2, 0, 0, 0, 0L);
    stat("2026-11-05", "51", 1, 0, 0, 0, 0L);

    mockMvc
        .perform(stats("2026-11-01", "2026-12-31"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(4))
        .andExpect(jsonPath("$[0].month").value("2026-11"))
        .andExpect(jsonPath("$[0].regionCode").value("51"))
        .andExpect(jsonPath("$[1].month").value("2026-11"))
        .andExpect(jsonPath("$[1].regionCode").value("43"))
        .andExpect(jsonPath("$[2].month").value("2026-12"))
        .andExpect(jsonPath("$[2].regionCode").value("51"))
        .andExpect(jsonPath("$[3].month").value("2026-12"))
        .andExpect(jsonPath("$[3].regionCode").value("43"));
  }

  @ParameterizedTest
  @CsvSource({", 2026-11-30, from", "2026-11-01, , to"})
  @DisplayName("[ADM-02] from 또는 to가 없으면 400 INVALID_INPUT(field는 빠진 쪽)이다")
  void missingDateIsInvalid(String from, String to, String field) throws Exception {
    MockHttpServletRequestBuilder request = get("/api/admin/stats").session(admin);
    if (from != null) {
      request.param("from", from);
    }
    if (to != null) {
      request.param("to", to);
    }

    mockMvc
        .perform(request)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors.length()").value(1))
        .andExpect(jsonPath("$.fieldErrors[0].field").value(field))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(REQUIRED));
  }

  @Test
  @DisplayName("[ADM-02] USER가 GET /api/admin/stats를 호출하면 403 FORBIDDEN이다")
  void userIsForbidden() throws Exception {
    mockMvc
        .perform(
            get("/api/admin/stats")
                .param("from", "2026-11-01")
                .param("to", "2026-11-30")
                .session(login("sta-user@farm.com")))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
  }

  private void stat(
      String date,
      String region,
      int posted,
      int headcount,
      int accepted,
      int applications,
      long amount) {
    StatsFixture.dailyStat(
        jdbc, LocalDate.parse(date), region, posted, headcount, accepted, applications, amount);
  }

  private MockHttpServletRequestBuilder stats(String from, String to) {
    return get("/api/admin/stats").param("from", from).param("to", to).session(admin);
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
