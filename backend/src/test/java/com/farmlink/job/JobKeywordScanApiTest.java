package com.farmlink.job;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import com.jayway.jsonpath.JsonPath;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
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
class JobKeywordScanApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final LocalDateTime CREATED = LocalDateTime.of(2031, 3, 1, 9, 0);
  private static final LocalDate WORK_DATE = LocalDate.of(2031, 4, 10);
  private static final int SCAN_MAX = 20_000;

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long posterId;

  @BeforeEach
  void setUp() {
    doReturn(NOW).when(clock).instant();
    posterId = MemberFixture.insert(jdbc, encoder, "poster@farm.com", "USER", "ACTIVE");
  }

  @ParameterizedTest
  @ValueSource(strings = {"latest", "wageDesc", "workDateAsc"})
  @DisplayName("[JOB-03] 검색어는 한 번에 정렬 순서로 공고 20,000건까지 살피고, 커서로 이으면 경계 앞뒤의 맞는 공고가 한 번씩 온다")
  void keywordScanStopsAndContinues(String sort) throws Exception {
    long last = matching(job(CREATED.minusDays(1), 90000, WORK_DATE.plusDays(1)));
    fillers();
    long first = matching(job(CREATED.plusDays(1), 110000, WORK_DATE.minusDays(1)));
    String idOrder = "workDateAsc".equals(sort) ? "ASC" : "DESC";
    List<Long> boundary =
        jdbc.queryForList(
            "SELECT id FROM job_post WHERE created_at = ? ORDER BY id "
                + idOrder
                + " LIMIT 2 OFFSET ?",
            Long.class,
            CREATED,
            SCAN_MAX - 2);
    for (long id : boundary) {
      matching(id);
      jdbc.update(
          "INSERT IGNORE INTO job_post_date (job_post_id, work_date) VALUES (?, ?)", id, WORK_DATE);
    }

    String firstPage = body(search(sort, 20));
    String secondPage = body(search(sort, 20).param("cursor", nextCursor(firstPage)));

    assertThat(ids(firstPage)).containsExactly((int) first, boundary.get(0).intValue());
    assertThat(ids(secondPage)).containsExactly(boundary.get(1).intValue(), (int) last);
    assertThat(nextCursor(secondPage)).isNull();
  }

  @Test
  @DisplayName("[JOB-03] 살핀 20,000건에 맞는 공고가 없고 더 남았으면 빈 목록에 다음 커서와 totalCapped=true가 온다")
  void emptyRangeKeepsCursor() throws Exception {
    long last = matching(job(CREATED.minusDays(1), 90000, WORK_DATE));
    fillers();

    String firstPage = body(search("latest", 20));

    assertThat(ids(firstPage)).isEmpty();
    assertThat((Integer) JsonPath.read(firstPage, "$.totalElements")).isZero();
    assertThat((Boolean) JsonPath.read(firstPage, "$.totalCapped")).isTrue();
    assertThat(ids(body(search("latest", 20).param("cursor", nextCursor(firstPage)))))
        .containsExactly((int) last);
  }

  @Test
  @DisplayName("[JOB-03] 한 쪽이 찬 검색어의 건수는 살핀 20,000건 안에서만 세고 totalCapped=true다")
  void totalCountsScannedRangeOnly() throws Exception {
    matching(job(CREATED.minusDays(1), 90000, WORK_DATE));
    fillers();
    matching(job(CREATED.plusDays(1), 100000, WORK_DATE));
    matching(job(CREATED.plusDays(2), 100000, WORK_DATE));

    String firstPage = body(search("latest", 1));

    assertThat((Integer) JsonPath.read(firstPage, "$.totalElements")).isEqualTo(2);
    assertThat((Boolean) JsonPath.read(firstPage, "$.totalCapped")).isTrue();
  }

  @Test
  @DisplayName("[JOB-03] 한 쪽이 차면 커서는 마지막 행을 가리켜 살핀 범위의 나머지 공고가 다음 쪽에 온다")
  void fullPageContinuesFromLastRow() throws Exception {
    long last = matching(job(CREATED.minusDays(1), 90000, WORK_DATE));
    fillers();
    long second = matching(job(CREATED.plusDays(1), 100000, WORK_DATE));
    long first = matching(job(CREATED.plusDays(2), 100000, WORK_DATE));

    String firstPage = body(search("latest", 1));
    String secondPage = body(search("latest", 1).param("cursor", nextCursor(firstPage)));
    String thirdPage = body(search("latest", 1).param("cursor", nextCursor(secondPage)));

    assertThat(ids(firstPage)).containsExactly((int) first);
    assertThat(ids(secondPage)).containsExactly((int) second);
    assertThat(ids(thirdPage)).containsExactly((int) last);
  }

  @Test
  @DisplayName("[JOB-03] 살핀 범위의 맞는 공고가 정확히 size건이면 건수는 size이고 다음 커서로 범위 밖 공고가 온다")
  void exactlyFullPageContinuesFromScanEnd() throws Exception {
    long last = matching(job(CREATED.minusDays(1), 90000, WORK_DATE));
    fillers();
    long first = matching(job(CREATED.plusDays(1), 100000, WORK_DATE));

    String firstPage = body(search("latest", 1));

    assertThat(ids(firstPage)).containsExactly((int) first);
    assertThat((Integer) JsonPath.read(firstPage, "$.totalElements")).isEqualTo(1);
    assertThat((Boolean) JsonPath.read(firstPage, "$.totalCapped")).isTrue();
    assertThat(ids(body(search("latest", 1).param("cursor", nextCursor(firstPage)))))
        .containsExactly((int) last);
  }

  @Test
  @DisplayName("[JOB-03] 남은 공고가 정확히 20,000건이면 모두 살핀 것이라 nextCursor는 null이고 totalCapped는 false다")
  void exactScanMaxHasNoNextPage() throws Exception {
    fillers();

    String firstPage = body(search("latest", 20));

    assertThat(ids(firstPage)).isEmpty();
    assertThat(nextCursor(firstPage)).isNull();
    assertThat((Boolean) JsonPath.read(firstPage, "$.totalCapped")).isFalse();
  }

  @ParameterizedTest
  @CsvSource({
    "regionCode, 11",
    "cropCode, RICE",
    "workTypeCode, WEEDING",
    "dateFrom, 2031-04-20",
    "dateTo, 2031-04-05",
    "minWage, 200000"
  })
  @DisplayName("[JOB-03] 검색어 없이 필터만 있어도 한 번에 공고 20,000건까지만 살피고, 커서로 이으면 그 뒤의 맞는 공고가 온다")
  void filterScanStopsAndContinues(String filter, String value) throws Exception {
    long last = job(CREATED.minusDays(1), 200000, WORK_DATE);
    LocalDate workDate =
        "dateTo".equals(filter) ? LocalDate.of(2031, 4, 5) : LocalDate.of(2031, 4, 20);
    jdbc.update(
        "UPDATE job_post SET region_code = '11', crop_code = 'RICE', work_type_code = 'WEEDING',"
            + " first_work_date = ?, last_work_date = ? WHERE id = ?",
        workDate,
        workDate,
        last);
    fillers();

    String firstPage = body(get("/api/jobs").param(filter, value));
    String secondPage =
        body(get("/api/jobs").param(filter, value).param("cursor", nextCursor(firstPage)));

    assertThat(ids(firstPage)).isEmpty();
    assertThat((Boolean) JsonPath.read(firstPage, "$.totalCapped")).isTrue();
    assertThat(ids(secondPage)).containsExactly((int) last);
    assertThat(nextCursor(secondPage)).isNull();
  }

  @Test
  @DisplayName("[JOB-03] 조건이 없는 목록은 살필 끝을 두지 않아 공고가 20,000건을 넘어도 건수가 1,000건까지 센 값이다")
  void listWithoutConditionIsNotBounded() throws Exception {
    job(CREATED.minusDays(1), 90000, WORK_DATE);
    fillers();
    jdbc.update("UPDATE job_post SET blinded_at = ? WHERE created_at = ?", CREATED, CREATED);

    String firstPage = body(get("/api/jobs"));

    assertThat(ids(firstPage)).hasSize(1);
    assertThat((Boolean) JsonPath.read(firstPage, "$.totalCapped")).isFalse();
  }

  @Test
  @DisplayName("[JOB-08] 기준 위치와 필터만 있는 검색도 살필 끝을 두지 않고 반경 안을 한 번에 모두 찾는다")
  void radiusFilterIsNotBounded() throws Exception {
    long last = job(CREATED.minusDays(1), 200000, WORK_DATE);
    jdbc.update("UPDATE job_post SET latitude = 37.5, longitude = 127.0 WHERE id = ?", last);
    fillers();

    String firstPage =
        body(
            get("/api/jobs")
                .session(login("poster@farm.com"))
                .param("minWage", "200000")
                .param("lat", "37.5")
                .param("lng", "127.0"));

    assertThat(ids(firstPage)).containsExactly((int) last);
    assertThat(nextCursor(firstPage)).isNull();
    assertThat((Boolean) JsonPath.read(firstPage, "$.totalCapped")).isFalse();
  }

  @Test
  @DisplayName("[JOB-08] 기준 위치가 있는 검색어는 살필 끝을 두지 않고 반경 안을 한 번에 모두 찾는다")
  void radiusKeywordIsNotBounded() throws Exception {
    long last = matching(job(CREATED.minusDays(1), 90000, WORK_DATE));
    jdbc.update("UPDATE job_post SET latitude = 37.5, longitude = 127.0 WHERE id = ?", last);
    fillers();

    String firstPage =
        body(
            search("latest", 20)
                .session(login("poster@farm.com"))
                .param("lat", "37.5")
                .param("lng", "127.0"));

    assertThat(ids(firstPage)).containsExactly((int) last);
    assertThat(nextCursor(firstPage)).isNull();
    assertThat((Boolean) JsonPath.read(firstPage, "$.totalCapped")).isFalse();
  }

  private long job(LocalDateTime createdAt, int wage, LocalDate workDate) {
    long id = JobFixture.insert(jdbc, posterId, "OPEN", createdAt, List.of(workDate));
    jdbc.update("UPDATE job_post SET daily_wage = ? WHERE id = ?", wage, id);
    return id;
  }

  private long matching(long id) {
    jdbc.update("UPDATE job_post SET title = '샤인머스캣 수확' WHERE id = ?", id);
    return id;
  }

  private void fillers() {
    long source = job(CREATED, 100000, WORK_DATE);
    jdbc.update(
        """
        INSERT INTO job_post
          (poster_id, title, region_code, crop_code, work_type_code, address,
           start_time, headcount, daily_wage, first_work_date, last_work_date, status,
           created_at, updated_at)
        WITH RECURSIVE seq (n) AS (SELECT 1 UNION ALL SELECT n + 1 FROM seq WHERE n < 1000)
        SELECT j.poster_id, j.title, j.region_code, j.crop_code, j.work_type_code, j.address,
               j.start_time, j.headcount, j.daily_wage, j.first_work_date, j.last_work_date,
               j.status, j.created_at, j.updated_at
        FROM job_post j JOIN seq a JOIN seq b ON b.n <= 20
        WHERE j.id = ? AND (a.n, b.n) <> (1, 1)
        """,
        source);
  }

  private String body(MockHttpServletRequestBuilder request) throws Exception {
    return mockMvc
        .perform(request)
        .andExpect(status().isOk())
        .andReturn()
        .getResponse()
        .getContentAsString();
  }

  private static MockHttpServletRequestBuilder search(String sort, int size) {
    return get("/api/jobs")
        .param("keyword", "샤인")
        .param("sort", sort)
        .param("size", String.valueOf(size));
  }

  private static List<Integer> ids(String body) {
    return JsonPath.read(body, "$.content[*].id");
  }

  private static String nextCursor(String body) {
    return JsonPath.read(body, "$.nextCursor");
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
