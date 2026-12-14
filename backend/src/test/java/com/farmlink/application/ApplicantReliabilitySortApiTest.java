package com.farmlink.application;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import com.farmlink.support.StatsFixture;
import com.jayway.jsonpath.JsonPath;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class ApplicantReliabilitySortApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long posterId;
  private long jobId;
  private LocalDate today;
  private MockHttpSession poster;
  private MockHttpSession stranger;
  private int seq;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
    today = LocalDate.now(clock);
    posterId = MemberFixture.insert(jdbc, encoder, "poster@farm.com", "USER", "ACTIVE");
    MemberFixture.insert(jdbc, encoder, "stranger@farm.com", "USER", "ACTIVE");
    poster = login("poster@farm.com");
    stranger = login("stranger@farm.com");
    jobId =
        JobFixture.insert(
            jdbc,
            posterId,
            "OPEN",
            LocalDateTime.of(2031, 3, 20, 9, 0),
            List.of(today.plusDays(5)));
  }

  @Test
  @DisplayName("[APP-08] sort=reliability는 노쇼가 적은 순, 완료가 많은 순, 지원이 빠른 순으로 정렬한다")
  void ordersByNoShowThenCompleted() throws Exception {
    long a = applicant("a", 9, 2, 9);
    long b = applicant("b", 1, 0, 10);
    long c = applicant("c", 5, 0, 11);

    assertThat(applicantIds("sort=reliability")).containsExactly(c, b, a);
  }

  @Test
  @DisplayName("[APP-08] 노쇼와 완료가 같으면 먼저 지원한 쪽이, 지원 시각도 같으면 id가 작은 쪽이 앞이다")
  void tiesBreakByAppliedAtThenId() throws Exception {
    long late = applicant("late", 1, 0, 12);
    long early = applicant("early", 1, 0, 9);
    long sameA = applicant("samea", 2, 0, 15);
    long sameB = applicant("sameb", 2, 0, 15);

    assertThat(applicantIds("sort=reliability")).containsExactly(sameA, sameB, early, late);
  }

  @Test
  @DisplayName("[APP-08] 90일 밖 노쇼만 있는 지원자가 90일 안 노쇼가 있는 지원자보다 앞이다")
  void noShowOutside90DaysDoesNotCount() throws Exception {
    long recent = applicant("recent", 1, 0, 9);
    StatsFixture.noShowOn(jdbc, posterId, recent, today.minusDays(3));
    long old = applicant("old", 1, 0, 10);
    StatsFixture.noShowOn(jdbc, posterId, old, today.minusDays(100));

    assertThat(applicantIds("sort=reliability")).containsExactly(old, recent);
  }

  @Test
  @DisplayName("[APP-08] sort가 없거나 appliedAt이거나 빈 값이면 지원 시각 오름차순이다")
  void defaultsToAppliedAt() throws Exception {
    long first = applicant("first", 0, 3, 9);
    long second = applicant("second", 5, 0, 10);
    long third = applicant("third", 0, 0, 10);

    assertThat(applicantIds("")).containsExactly(first, second, third);
    assertThat(applicantIds("sort=appliedAt")).containsExactly(first, second, third);
    assertThat(applicantIds("sort=")).containsExactly(first, second, third);
  }

  @Test
  @DisplayName("[APP-08] 허용 목록 밖의 sort는 400 INVALID_INPUT이고 field는 sort다")
  void rejectsUnknownSort() throws Exception {
    for (String sort : List.of("latest", "RELIABILITY", "noShow")) {
      mockMvc
          .perform(get("/api/jobs/{id}/applications?sort={sort}", jobId, sort).session(poster))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
          .andExpect(jsonPath("$.fieldErrors.length()").value(1))
          .andExpect(jsonPath("$.fieldErrors[0].field").value("sort"))
          .andExpect(jsonPath("$.fieldErrors[0].message").value("형식이 맞지 않습니다. 값을 확인하세요."));
    }
  }

  @Test
  @DisplayName("[APP-08] 페이지를 나눠 읽어도 11건이 겹침과 빠짐 없이 전체 순서와 같다")
  void pagesCoverAllInOrder() throws Exception {
    for (int i = 0; i < 11; i++) {
      applicant("p" + i, i % 4, i % 3, 9 + i % 5);
    }
    List<Long> whole = applicantIds("sort=reliability&size=100");

    List<Long> paged = new ArrayList<>();
    for (int page = 0; page < 3; page++) {
      String body = list("sort=reliability&size=5&page=" + page);
      assertThat(JsonPath.<Integer>read(body, "$.totalElements")).isEqualTo(11);
      paged.addAll(ids(body));
    }

    assertThat(whole).hasSize(11);
    assertThat(paged).isEqualTo(whole);
  }

  @Test
  @DisplayName("[APP-08] status 필터와 함께 쓰면 그 상태 안에서만 정렬하고 totalElements가 그 수다")
  void sortsWithinStatusFilter() throws Exception {
    long a = applicant("a", 1, 1, 9);
    long b = applicant("b", 3, 0, 10);
    long rejected = applicant("r", 9, 0, 11);
    jdbc.update("UPDATE job_application SET status = 'REJECTED' WHERE applicant_id = ?", rejected);

    String body = list("status=APPLIED&sort=reliability");

    assertThat(ids(body)).containsExactly(b, a);
    assertThat(JsonPath.<Integer>read(body, "$.totalElements")).isEqualTo(2);
  }

  @Test
  @DisplayName("[APP-08] 정렬은 applicant의 noShowCount90d와 completedCount 값을 바꾸지 않는다")
  void sortDoesNotChangeStats() throws Exception {
    long a = applicant("a", 2, 1, 9);
    long b = applicant("b", 4, 0, 10);
    applicant("c", 0, 0, 11);

    String byApplied = list("sort=appliedAt");
    String byReliability = list("sort=reliability");

    for (long id : List.of(a, b)) {
      String path = "$.content[?(@.applicant.id==%d)].applicant".formatted(id);
      assertThat(JsonPath.<List<Object>>read(byReliability, path))
          .isEqualTo(JsonPath.<List<Object>>read(byApplied, path));
    }
    assertThat(
            JsonPath.<List<Integer>>read(
                    byReliability,
                    "$.content[?(@.applicant.id==%d)].applicant.noShowCount90d".formatted(a))
                .get(0))
        .isEqualTo(1);
    assertThat(
            JsonPath.<List<Integer>>read(
                    byReliability,
                    "$.content[?(@.applicant.id==%d)].applicant.completedCount".formatted(b))
                .get(0))
        .isEqualTo(4);
  }

  @Test
  @DisplayName("[APP-08] sort=reliability여도 구인자가 아니면 403, 비로그인은 401, 없는 공고는 404다")
  void accessChecksComeFirst() throws Exception {
    mockMvc
        .perform(get("/api/jobs/{id}/applications?sort=reliability", jobId).session(stranger))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    mockMvc
        .perform(get("/api/jobs/{id}/applications?sort=reliability", jobId))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    mockMvc
        .perform(get("/api/jobs/{id}/applications?sort=reliability", jobId + 9999).session(poster))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName("[GRD-07] sort 없이 호출한 지원자 목록은 이전과 같은 지원 시각순 응답이다")
  void withoutSortKeepsPreviousResponse() throws Exception {
    long first = applicant("first", 0, 2, 9);
    long second = applicant("second", 3, 0, 10);

    mockMvc
        .perform(get("/api/jobs/{id}/applications", jobId).session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].applicant.id").value(first))
        .andExpect(jsonPath("$.content[0].applicant.noShowCount90d").value(2))
        .andExpect(jsonPath("$.content[1].applicant.id").value(second))
        .andExpect(jsonPath("$.content[1].applicant.completedCount").value(3))
        .andExpect(jsonPath("$.totalElements").value(2));
  }

  private long applicant(String name, int completed, int noShows, int appliedHour) {
    long id = MemberFixture.insert(jdbc, encoder, name + seq++ + "@farm.com", "USER", "ACTIVE");
    LocalDateTime finished = LocalDateTime.of(2031, 3, 30, 9, 0);
    for (int i = 0; i < completed; i++) {
      long done = StatsFixture.completedJob(jdbc, posterId, finished);
      StatsFixture.completedApplication(jdbc, done, id, finished);
    }
    for (int i = 0; i < noShows; i++) {
      StatsFixture.noShowOn(jdbc, posterId, id, today.minusDays(3 + i));
    }
    ApplicationFixture.insert(
        jdbc, jobId, id, "APPLIED", LocalDateTime.of(2031, 3, 25, appliedHour, 0));
    return id;
  }

  private List<Long> applicantIds(String query) throws Exception {
    return ids(list(query));
  }

  private List<Long> ids(String body) {
    return JsonPath.<List<Number>>read(body, "$.content[*].applicant.id").stream()
        .map(Number::longValue)
        .toList();
  }

  private String list(String query) throws Exception {
    return mockMvc
        .perform(get("/api/jobs/{id}/applications?" + query, jobId).session(poster))
        .andExpect(status().isOk())
        .andReturn()
        .getResponse()
        .getContentAsString();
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
