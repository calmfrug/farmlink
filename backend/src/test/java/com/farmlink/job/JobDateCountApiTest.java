package com.farmlink.job;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.BlockFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import com.jayway.jsonpath.JsonPath;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
class JobDateCountApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final LocalDate APR_28 = LocalDate.of(2031, 4, 28);
  private static final LocalDate APR_29 = APR_28.plusDays(1);
  private static final LocalDate APR_30 = APR_28.plusDays(2);
  private static final LocalDate MAY_1 = APR_28.plusDays(3);
  private static final String URL = "/api/jobs/date-counts";
  private static final String REQUIRED_MESSAGE = "필수 항목입니다. 값을 입력하거나 고르세요.";
  private static final String TYPE_MISMATCH = "형식이 맞지 않습니다. 값을 확인하세요.";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long posterId;

  @BeforeEach
  void setUp() {
    doReturn(NOW).when(clock).instant();
    posterId = MemberFixture.insert(jdbc, encoder, "dc-poster@farm.com", "USER", "ACTIVE");
  }

  @Test
  @DisplayName("[JOB-03] 작업일이 28, 29일인 공고와 28일인 공고가 있으면 28~31일의 수는 28일 2, 29일 1이고 다른 날은 없다")
  void countsJobsOnEachWorkDate() throws Exception {
    job(APR_28, APR_29);
    job(APR_28);

    mockMvc
        .perform(counts(APR_28, MAY_1))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[*].workDate").value(contains("2031-04-28", "2031-04-29")))
        .andExpect(jsonPath("$[*].count").value(contains(2, 1)));
  }

  @Test
  @DisplayName("[JOB-03] 작업일이 28, 30일인 공고는 29일의 수와 29일 하루 검색에 없고, 28~29일 기간 검색에는 있다")
  void skippedDayIsNotAWorkDate() throws Exception {
    job(APR_28, APR_30);

    mockMvc
        .perform(counts(APR_28, MAY_1))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[*].workDate").value(contains("2031-04-28", "2031-04-30")));
    mockMvc
        .perform(search(APR_29, APR_29))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(0));
    mockMvc
        .perform(search(APR_28, APR_29))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1));
  }

  @Test
  @DisplayName("[JOB-03] 첫 작업일이 오늘인 공고는 날짜별 수와 검색, 건수에서 빠지고 내일인 공고는 나온다")
  void excludesJobsStartingToday() throws Exception {
    LocalDate today = LocalDate.of(2031, 4, 1);
    LocalDate tomorrow = today.plusDays(1);
    job(today.minusDays(1), tomorrow);
    job(today, tomorrow);
    long first = job(tomorrow);
    long second = job(tomorrow);

    mockMvc
        .perform(counts(today, tomorrow))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[*].workDate").value(contains("2031-04-02")))
        .andExpect(jsonPath("$[*].count").value(contains(2)));
    for (MockHttpServletRequestBuilder search :
        List.of(get("/api/jobs"), search(today, tomorrow))) {
      mockMvc
          .perform(search)
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.content[*].id").value(contains((int) second, (int) first)))
          .andExpect(jsonPath("$.totalElements").value(2));
    }
    mockMvc
        .perform(get("/api/jobs").param("size", "1"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id").value(contains((int) second)))
        .andExpect(jsonPath("$.totalElements").value(2));
  }

  @Test
  @DisplayName("[JOB-03] 검색하는 사이 자정이 지나도 목록과 건수는 같은 오늘로 거른다")
  void searchUsesOneTodayAcrossMidnight() throws Exception {
    job(LocalDate.of(2031, 4, 2));
    job(LocalDate.of(2031, 4, 2));
    Instant beforeMidnight = Instant.parse("2031-04-01T14:59:59Z");
    doReturn(beforeMidnight, beforeMidnight.plusSeconds(1)).when(clock).instant();

    mockMvc
        .perform(get("/api/jobs").param("size", "1"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.totalElements").value(2));
  }

  @Test
  @DisplayName("[JOB-03] 첫 작업일이 오늘인 공고도 상세와 작성자의 내 공고에는 나온다")
  void keepsJobsStartingTodayOutsideSearch() throws Exception {
    long startsToday = job(LocalDate.of(2031, 4, 1));
    MockHttpSession poster = login("dc-poster@farm.com");

    mockMvc.perform(get("/api/jobs/" + startsToday)).andExpect(status().isOk());
    mockMvc
        .perform(get("/api/jobs/mine").session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id").value(contains((int) startsToday)));
  }

  @Test
  @DisplayName("[JOB-03] 지역, 품목, 작업 종류, 급여 방식, 최소 급여, 반경, 검색어 조건마다 날짜별 수는 그날 하루로 검색한 건수와 같다")
  void countsEqualOneDaySearch() throws Exception {
    long base = job(APR_28, APR_30);
    place(base, 36.5, 128.7);
    long seoul = job(APR_28, APR_29);
    jdbc.update("UPDATE job_post SET region_code = '11' WHERE id = ?", seoul);
    place(seoul, 37.5, 127.0);
    long vegetable = job(APR_29, MAY_1);
    jdbc.update(
        "UPDATE job_post SET crop_code = 'VEGETABLE', work_type_code = 'PRUNING' WHERE id = ?",
        vegetable);
    long hourly = job(APR_28);
    makeHourly(hourly);
    long titled = job(APR_30);
    jdbc.update("UPDATE job_post SET title = '고추 심기 일손' WHERE id = ?", titled);
    MockHttpSession session = login();
    Map<Map<String, String>, Integer> expectedTotals = new LinkedHashMap<>();
    expectedTotals.put(Map.of(), 8);
    expectedTotals.put(Map.of("regionCode", "11"), 2);
    expectedTotals.put(Map.of("cropCode", "VEGETABLE"), 2);
    expectedTotals.put(Map.of("workTypeCode", "PRUNING"), 2);
    expectedTotals.put(Map.of("wageType", "HOURLY"), 1);
    expectedTotals.put(Map.of("wageType", "DAILY"), 7);
    expectedTotals.put(Map.of("minWage", "100000"), 7);
    expectedTotals.put(Map.of("lat", "36.5", "lng", "128.7", "radiusKm", "5"), 2);
    expectedTotals.put(Map.of("keyword", " 고추 ", "searchType", "title"), 1);
    expectedTotals.put(Map.of("keyword", "사과", "regionCode", "47", "wageType", "DAILY"), 4);

    for (Map.Entry<Map<String, String>, Integer> expected : expectedTotals.entrySet()) {
      Map<String, String> filter = expected.getKey();
      Map<String, Integer> counts = countsByDate(filter, session);
      assertThat(counts.values().stream().mapToInt(Integer::intValue).sum())
          .as(filter.toString())
          .isEqualTo(expected.getValue());
      for (LocalDate date = APR_28; !date.isAfter(MAY_1); date = date.plusDays(1)) {
        assertThat(counts.getOrDefault(date.toString(), 0))
            .as("%s %s", filter, date)
            .isEqualTo(oneDayTotal(filter, date, session));
      }
    }
  }

  @Test
  @DisplayName("[JOB-03] 내린 공고, 임시로 가린 공고, 마감한 공고, 정지된 구인자의 공고, 차단한 회원의 공고는 세지 않는다")
  void countsOnlyVisibleJobs() throws Exception {
    job(APR_28);
    insert(posterId, "HIDDEN", APR_28);
    insert(posterId, "CLOSED", APR_28);
    long blinded = job(APR_28);
    jdbc.update("UPDATE job_post SET blinded_at = created_at WHERE id = ?", blinded);
    insert(
        MemberFixture.insert(jdbc, encoder, "dc-sus@farm.com", "USER", "SUSPENDED"),
        "OPEN",
        APR_28);
    long blockedPoster =
        MemberFixture.insert(jdbc, encoder, "dc-blocked@farm.com", "USER", "ACTIVE");
    insert(blockedPoster, "OPEN", APR_28);
    long adminId = MemberFixture.insert(jdbc, encoder, "dc-admin@farm.com", "ADMIN", "ACTIVE");
    MockHttpSession session = login();
    BlockFixture.active(jdbc, viewerId(), blockedPoster, adminId);

    assertThat(countsByDate(Map.of(), session)).isEqualTo(Map.of("2031-04-28", 1));
    mockMvc
        .perform(counts(APR_28, MAY_1))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[*].count").value(contains(2)));
  }

  @Test
  @DisplayName("[JOB-03] 비로그인이 기준 위치나 작성자 검색어로 수를 요청하면 검색과 같이 401이다")
  void anonymousCannotUseBasePointOrPosterKeyword() throws Exception {
    mockMvc
        .perform(counts(APR_28, MAY_1).param("lat", "36.5").param("lng", "128.7"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    mockMvc
        .perform(counts(APR_28, MAY_1).param("keyword", "김농부").param("searchType", "poster"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
  }

  @Test
  @DisplayName("[JOB-03] 비로그인의 검색어 수는 글에 번지가 있는 공고를 검색처럼 뺀다 (E-44)")
  void anonymousKeywordSkipsJobsWithHiddenNumber() throws Exception {
    job(APR_28);
    long numbered = job(APR_28);
    jdbc.update("UPDATE job_post SET description = '일직면 123-4 앞' WHERE id = ?", numbered);

    mockMvc
        .perform(counts(APR_28, MAY_1).param("keyword", "일손"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[*].count").value(contains(1)));
  }

  @ParameterizedTest
  @CsvSource({
    "2031-04-28, 2031-06-09, 기간은 최대 42일까지 고를 수 있습니다.",
    "2031-04-28, 2031-04-27, 시작일이 종료일보다 늦습니다. 기간을 다시 고르세요.",
    "2031-04-28, +10000-01-01, 선택할 수 없는 날짜입니다. 날짜를 다시 고르세요."
  })
  @DisplayName("[JOB-03] to가 from부터 42일 뒤이거나 from보다 빠르거나 MySQL DATE 범위 밖이면 400이고 field to다")
  void rejectsWrongPeriod(String from, String to, String message) throws Exception {
    mockMvc
        .perform(get(URL).param("from", from).param("to", to))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors.length()").value(1))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("to"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(message));
  }

  @Test
  @DisplayName("[JOB-03] to가 from부터 41일 뒤이면 200이고 마지막 날도 센다")
  void acceptsSixWeeks() throws Exception {
    LocalDate last = APR_28.plusDays(41);
    job(last);

    mockMvc
        .perform(counts(APR_28, last))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[*].workDate").value(contains("2031-06-08")));
  }

  @ParameterizedTest
  @ValueSource(strings = {"from", "to"})
  @DisplayName("[JOB-03] from이나 to가 없으면 400이고 없는 필드를 알린다")
  void requiresPeriod(String missing) throws Exception {
    mockMvc
        .perform(get(URL).param(missing.equals("from") ? "to" : "from", "2031-04-28"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors.length()").value(1))
        .andExpect(jsonPath("$.fieldErrors[0].field").value(missing))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(REQUIRED_MESSAGE));
  }

  @Test
  @DisplayName("[JOB-03] 시급 공고와 일당 공고가 있으면 wageType=HOURLY는 시급 공고만, DAILY는 일당 공고만 온다")
  void searchFiltersByWageType() throws Exception {
    long daily = job(APR_28);
    long hourly = job(APR_28);
    makeHourly(hourly);

    mockMvc
        .perform(get("/api/jobs").param("wageType", "HOURLY"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id").value(contains((int) hourly)));
    mockMvc
        .perform(get("/api/jobs").param("wageType", "DAILY"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id").value(contains((int) daily)));
  }

  @Test
  @DisplayName("[JOB-03] 시급 공고 2건과 일당 공고 1건에서 wageType=HOURLY, size=1이면 totalElements는 2다")
  void wageTypeCountsOnlyMatches() throws Exception {
    job(APR_28);
    long first = job(APR_28);
    long second = job(APR_28);
    makeHourly(first);
    makeHourly(second);

    mockMvc
        .perform(get("/api/jobs").param("wageType", "HOURLY").param("size", "1"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.totalElements").value(2));
  }

  @ParameterizedTest
  @ValueSource(strings = {"/api/jobs", URL + "?from=2031-04-28&to=2031-04-28"})
  @DisplayName("[JOB-03] 허용 목록 밖 wageType이면 검색과 수 모두 400이고 field wageType이다")
  void rejectsUnknownWageType(String url) throws Exception {
    mockMvc
        .perform(get(url).param("wageType", "MONTHLY"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("wageType"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(TYPE_MISMATCH));
  }

  @Test
  @DisplayName("[JOB-03] 모집 3명이고 28일에 1명을 수락했으면 28일 하루 검색의 remainingOnDate는 2이고 기간 검색에서는 null이다")
  void remainingOnDateOnlyForOneDay() throws Exception {
    long id = job(APR_28, APR_29);
    jdbc.update(
        "UPDATE job_post_date SET accepted_count = 1 WHERE job_post_id = ? AND work_date = ?",
        id,
        APR_28);

    mockMvc
        .perform(search(APR_28, APR_28))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].remainingOnDate").value(2))
        .andExpect(jsonPath("$.content[0].remainingHeadcount").value(3));
    mockMvc
        .perform(search(APR_28, APR_29))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.content[0].remainingOnDate").isEmpty());
  }

  private long job(LocalDate... workDates) {
    return insert(posterId, "OPEN", workDates);
  }

  private long insert(long owner, String status, LocalDate... workDates) {
    return JobFixture.insert(
        jdbc, owner, status, LocalDateTime.of(2031, 3, 1, 9, 0), List.of(workDates));
  }

  private void makeHourly(long jobId) {
    jdbc.update(
        "UPDATE job_post SET start_time = '09:00', end_time = '13:00', hourly_wage = 12000,"
            + " daily_wage = 48000 WHERE id = ?",
        jobId);
  }

  private void place(long jobId, double lat, double lng) {
    jdbc.update("UPDATE job_post SET latitude = ?, longitude = ? WHERE id = ?", lat, lng, jobId);
  }

  private static MockHttpServletRequestBuilder counts(LocalDate from, LocalDate to) {
    return get(URL).param("from", from.toString()).param("to", to.toString());
  }

  private static MockHttpServletRequestBuilder search(LocalDate from, LocalDate to) {
    return get("/api/jobs").param("dateFrom", from.toString()).param("dateTo", to.toString());
  }

  private Map<String, Integer> countsByDate(Map<String, String> filter, MockHttpSession session)
      throws Exception {
    List<Map<String, Object>> rows =
        JsonPath.read(body(counts(APR_28, MAY_1), filter, session), "$");
    Map<String, Integer> counts = new LinkedHashMap<>();
    rows.forEach(row -> counts.put((String) row.get("workDate"), (Integer) row.get("count")));
    return counts;
  }

  private int oneDayTotal(Map<String, String> filter, LocalDate date, MockHttpSession session)
      throws Exception {
    return JsonPath.read(body(search(date, date), filter, session), "$.totalElements");
  }

  private String body(
      MockHttpServletRequestBuilder request, Map<String, String> filter, MockHttpSession session)
      throws Exception {
    filter.forEach(request::param);
    return mockMvc
        .perform(request.session(session))
        .andExpect(status().isOk())
        .andReturn()
        .getResponse()
        .getContentAsString();
  }

  private long viewerId() {
    return jdbc.queryForObject(
        "SELECT id FROM member WHERE email = 'dc-viewer@farm.com'", Long.class);
  }

  private MockHttpSession login() throws Exception {
    MemberFixture.insert(jdbc, encoder, "dc-viewer@farm.com", "USER", "ACTIVE");
    return login("dc-viewer@farm.com");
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
