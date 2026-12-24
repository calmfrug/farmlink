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

import com.farmlink.common.cursor.CursorToken;
import com.farmlink.support.BlockFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import com.jayway.jsonpath.JsonPath;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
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
class JobSearchCursorApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final LocalDateTime CREATED = LocalDateTime.of(2031, 3, 1, 9, 0);
  private static final LocalDate WORK_DATE = LocalDate.of(2031, 4, 10);
  private static final String INVALID_CURSOR = "목록 위치가 올바르지 않습니다. 처음부터 다시 검색하세요.";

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
  @DisplayName("[JOB-03] 정렬 값이 모두 같은 공고 5건을 2건씩 넘기면 한 번에 읽은 순서와 같고 마지막 쪽의 nextCursor는 null이다")
  void tiedPagesKeepOrder(String sort) throws Exception {
    for (int i = 0; i < 5; i++) {
      job(CREATED, 100000, WORK_DATE);
    }
    List<Integer> whole = ids(page(sort, null, 100));

    List<Integer> seen = new ArrayList<>();
    String cursor = null;
    for (int i = 0; i < 3; i++) {
      String body = page(sort, cursor, 2);
      seen.addAll(ids(body));
      cursor = nextCursor(body);
    }

    assertThat(whole).hasSize(5);
    assertThat(seen).containsExactlyElementsOf(whole);
    assertThat(cursor).isNull();
  }

  @ParameterizedTest
  @ValueSource(strings = {"latest", "wageDesc", "workDateAsc"})
  @DisplayName("[JOB-03] 첫 쪽을 읽은 뒤 맨 앞에 올 공고가 등록되고 읽은 공고가 마감돼도 다음 쪽은 남은 공고를 겹치거나 빠뜨리지 않는다")
  void changesBetweenPagesDoNotShiftRows(String sort) throws Exception {
    for (int i = 0; i < 5; i++) {
      job(CREATED.plusHours(i), 100000 + i * 10000, WORK_DATE.plusDays(i));
    }
    List<Integer> whole = ids(page(sort, null, 100));
    String first = page(sort, null, 2);

    job(CREATED.plusDays(1), 200000, WORK_DATE.minusDays(1));
    jdbc.update("UPDATE job_post SET status = 'CLOSED' WHERE id = ?", whole.get(0));
    String second = page(sort, nextCursor(first), 2);
    String third = page(sort, nextCursor(second), 2);

    assertThat(ids(first)).containsExactlyElementsOf(whole.subList(0, 2));
    assertThat(ids(second)).containsExactlyElementsOf(whole.subList(2, 4));
    assertThat(ids(third)).containsExactlyElementsOf(whole.subList(4, 5));
  }

  @Test
  @DisplayName("[JOB-03] 커서가 가리키는 공고가 마감되고 삭제돼도 그다음 공고부터 온다")
  void cursorSurvivesDeletedRow() throws Exception {
    long last = job(CREATED, 100000, WORK_DATE);
    long pointed = job(CREATED.plusHours(1), 100000, WORK_DATE);
    String first = page("latest", null, 1);

    jdbc.update("DELETE FROM job_post_date WHERE job_post_id = ?", pointed);
    jdbc.update("DELETE FROM job_post WHERE id = ?", pointed);

    assertThat(ids(first)).containsExactly((int) pointed);
    assertThat(ids(page("latest", nextCursor(first), 1))).containsExactly((int) last);
  }

  @Test
  @DisplayName("[JOB-03] 다음 쪽에서도 임시로 가려진 공고와 정지된 구인자의 공고는 빠지고 건수는 세지 않는다")
  void nextPageKeepsVisibilityFilters() throws Exception {
    long visible = job(CREATED, 100000, WORK_DATE);
    long blinded = job(CREATED.plusHours(1), 100000, WORK_DATE);
    long suspendedId = MemberFixture.insert(jdbc, encoder, "sus@farm.com", "USER", "SUSPENDED");
    JobFixture.insert(jdbc, suspendedId, "OPEN", CREATED.plusHours(2), List.of(WORK_DATE));
    job(CREATED.plusHours(3), 100000, WORK_DATE);
    String first = page("latest", null, 1);
    jdbc.update("UPDATE job_post SET blinded_at = ? WHERE id = ?", CREATED, blinded);

    mockMvc
        .perform(request("latest", nextCursor(first), 1))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id").value(contains((int) visible)))
        .andExpect(jsonPath("$.totalElements").value((Object) null))
        .andExpect(jsonPath("$.totalCapped").value((Object) null));
  }

  @Test
  @DisplayName("[RPT-06] 다음 쪽에서도 차단 관계인 구인자의 공고는 빠진다")
  void nextPageHidesBlockedPoster() throws Exception {
    long visible = job(CREATED, 100000, WORK_DATE);
    long blockedId = MemberFixture.insert(jdbc, encoder, "blocked@farm.com", "USER", "ACTIVE");
    JobFixture.insert(jdbc, blockedId, "OPEN", CREATED.plusHours(1), List.of(WORK_DATE));
    job(CREATED.plusHours(2), 100000, WORK_DATE);
    long viewerId = MemberFixture.insert(jdbc, encoder, "viewer@farm.com", "USER", "ACTIVE");
    long adminId = MemberFixture.insert(jdbc, encoder, "admin@farm.com", "ADMIN", "ACTIVE");
    BlockFixture.active(jdbc, viewerId, blockedId, adminId);
    String first = page("latest", null, 1);

    mockMvc
        .perform(request("latest", nextCursor(first), 2).session(login("viewer@farm.com")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id").value(contains((int) visible)));
  }

  @Test
  @DisplayName("[JOB-03] size=1에 맞는 공고 2건과 맞지 않는 공고가 있으면 totalElements는 2다")
  void totalCountsOnlyMatching() throws Exception {
    job(CREATED, 100000, WORK_DATE);
    job(CREATED, 100000, WORK_DATE);
    job(CREATED, 90000, WORK_DATE);

    mockMvc
        .perform(request("latest", null, 1).param("minWage", "100000"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.totalElements").value(2))
        .andExpect(jsonPath("$.totalCapped").value(false));
  }

  @Test
  @DisplayName("[JOB-08] 반경 안 공고가 1,001건이면 건수는 1,000에서 멈추고 거리순은 1,000번째 공고에서 끝난다")
  void totalAndDistanceDepthStopAtMax() throws Exception {
    long source = job(CREATED, 100000, WORK_DATE);
    jdbc.update("UPDATE job_post SET latitude = 37.5, longitude = 127.0 WHERE id = ?", source);
    jdbc.update(
        """
        INSERT INTO job_post
          (poster_id, title, region_code, crop_code, work_type_code, address, latitude, longitude,
           start_time, headcount, daily_wage, first_work_date, last_work_date, status,
           created_at, updated_at)
        WITH RECURSIVE seq (n) AS (SELECT 1 UNION ALL SELECT n + 1 FROM seq WHERE n < 1000)
        SELECT j.poster_id, j.title, j.region_code, j.crop_code, j.work_type_code, j.address,
               j.latitude, j.longitude, j.start_time, j.headcount, j.daily_wage,
               j.first_work_date, j.last_work_date, j.status, j.created_at, j.updated_at
        FROM job_post j JOIN seq WHERE j.id = ?
        """,
        source);
    jdbc.update(
        """
        INSERT INTO job_post_date (job_post_id, work_date)
        SELECT id, first_work_date FROM job_post WHERE poster_id = ? AND id <> ?
        """,
        posterId,
        source);

    mockMvc
        .perform(near(null, 20))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1000))
        .andExpect(jsonPath("$.totalCapped").value(true));
    mockMvc
        .perform(near(new CursorToken("distanceAsc", "980", 0).encode(), 100))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(20))
        .andExpect(jsonPath("$.nextCursor").value((Object) null));
  }

  static Stream<String> invalidCursors() {
    String latest = new CursorToken("latest", "2031-03-01T09:00", 1).encode();
    return Stream.of(
        "!!!",
        "abc",
        latest + "=",
        latest.substring(0, latest.length() - 4),
        new CursorToken("wageDesc", "100000", 1).encode(),
        new CursorToken("seekerLatest", "2031-03-01T09:00", 1).encode(),
        new CursorToken("latest", "2031-03-01T09:00:00", 1).encode(),
        new CursorToken("latest", "2031-03-01", 1).encode(),
        new CursorToken("latest", "+10000-03-01T09:00", 1).encode(),
        new CursorToken("latest", "9999-12-31T23:59:59.999999999", 1).encode(),
        new CursorToken("latest", "2031-03-01T09:00", 0).encode(),
        new CursorToken("latest", "2031-03-01T09:00|1", 1).encode());
  }

  @ParameterizedTest
  @MethodSource("invalidCursors")
  @DisplayName("[JOB-03] 깨졌거나 다른 정렬의 것이거나 값이 범위 밖인 커서면 400 INVALID_INPUT이고 field cursor다")
  void rejectsInvalidCursor(String cursor) throws Exception {
    expectInvalidCursor(request("latest", cursor, 20));
  }

  @ParameterizedTest
  @CsvSource({
    "wageDesc, -1", "wageDesc, +100000", "wageDesc, 99999999999",
    "workDateAsc, 0999-12-31", "workDateAsc, 2031-02-30", "workDateAsc, 100000"
  })
  @DisplayName("[JOB-03] 일당순과 작업일순 커서의 값이 범위 밖이거나 형식이 다르면 400 INVALID_INPUT이고 field cursor다")
  void rejectsInvalidSortKey(String sort, String key) throws Exception {
    expectInvalidCursor(request(sort, new CursorToken(sort, key, 1).encode(), 20));
  }

  @Test
  @DisplayName("[JOB-08] 거리순 커서의 id 자리가 0이 아니면 400 INVALID_INPUT이고 field cursor다")
  void rejectsDistanceCursorWithId() throws Exception {
    expectInvalidCursor(near(new CursorToken("distanceAsc", "20", 1).encode(), 20));
  }

  @ParameterizedTest
  @ValueSource(strings = {"0", "1000", "-20", "+20", "a"})
  @DisplayName("[JOB-08] 거리순 커서의 위치가 1~999 밖이거나 숫자가 아니면 400 INVALID_INPUT이고 field cursor다")
  void rejectsInvalidDistanceCursor(String offset) throws Exception {
    expectInvalidCursor(near(new CursorToken("distanceAsc", offset, 0).encode(), 20));
  }

  private void expectInvalidCursor(MockHttpServletRequestBuilder request) throws Exception {
    mockMvc
        .perform(request)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors.length()").value(1))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("cursor"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(INVALID_CURSOR));
  }

  private long job(LocalDateTime createdAt, int wage, LocalDate workDate) {
    long id = JobFixture.insert(jdbc, posterId, "OPEN", createdAt, List.of(workDate));
    jdbc.update("UPDATE job_post SET daily_wage = ? WHERE id = ?", wage, id);
    return id;
  }

  private String page(String sort, String cursor, int size) throws Exception {
    return mockMvc
        .perform(request(sort, cursor, size))
        .andExpect(status().isOk())
        .andReturn()
        .getResponse()
        .getContentAsString();
  }

  private static MockHttpServletRequestBuilder request(String sort, String cursor, int size) {
    MockHttpServletRequestBuilder request =
        get("/api/jobs").param("sort", sort).param("size", String.valueOf(size));
    return cursor == null ? request : request.param("cursor", cursor);
  }

  private MockHttpServletRequestBuilder near(String cursor, int size) throws Exception {
    return request("distanceAsc", cursor, size)
        .session(login("poster@farm.com"))
        .param("lat", "37.5")
        .param("lng", "127.0");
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

  private static List<Integer> ids(String body) {
    return JsonPath.read(body, "$.content[*].id");
  }

  private static String nextCursor(String body) {
    return JsonPath.read(body, "$.nextCursor");
  }
}
