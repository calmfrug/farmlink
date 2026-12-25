package com.farmlink.grade;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.sameOrigin;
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
class GradeAllTimeStatsApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final LocalDateTime RECENT = LocalDateTime.of(2031, 3, 30, 9, 0);
  private static final LocalDateTime OLD = LocalDateTime.of(2029, 3, 30, 9, 0);

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long otherId;
  private long otherJobId;
  private long targetId;
  private MockHttpSession viewer;
  private MockHttpSession admin;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
    otherId = MemberFixture.insert(jdbc, encoder, "other@farm.com", "USER", "ACTIVE");
    targetId = MemberFixture.insert(jdbc, encoder, "target@farm.com", "USER", "ACTIVE");
    MemberFixture.insert(jdbc, encoder, "admin@farm.com", "ADMIN", "ACTIVE");
    viewer = login("other@farm.com");
    admin = login("admin@farm.com");
    otherJobId = JobFixture.insert(jdbc, otherId, "CLOSED");
    completed(targetId, 38, OLD);
    completed(targetId, 2, RECENT);
    StatsFixture.reviewOfWorker(jdbc, otherId, targetId, 2, OLD);
    StatsFixture.reviewOfWorker(jdbc, otherId, targetId, 2, OLD);
    StatsFixture.reviewOfWorker(jdbc, otherId, targetId, 4, RECENT);
    StatsFixture.reviewOfWorker(jdbc, otherId, targetId, 4, RECENT);
  }

  @Test
  @DisplayName("[GRD-02] 완료 40건(1년 안 2건)인 회원의 프로필 completedCount는 40이고 평점도 전체 기간 값이다")
  void profileKeepsAllTimeValues() throws Exception {
    mockMvc
        .perform(get("/api/members/{id}/profile", targetId).session(viewer))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.completedCount").value(40))
        .andExpect(jsonPath("$.avgRating").value(3.0));
  }

  @Test
  @DisplayName("[GRD-02] 완료 40건(1년 안 2건)인 구인자 공고의 JobDetail.poster는 전체 기간 값이다")
  void jobDetailPosterKeepsAllTimeValues() throws Exception {
    long job =
        JobFixture.insert(
            jdbc,
            targetId,
            "OPEN",
            LocalDateTime.of(2031, 3, 20, 9, 0),
            List.of(LocalDate.of(2031, 4, 6)));

    mockMvc
        .perform(get("/api/jobs/{id}", job))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.poster.completedCount").value(40))
        .andExpect(jsonPath("$.poster.avgRating").value(3.0));
  }

  @Test
  @DisplayName("[GRD-02] 완료 40건(1년 안 2건)인 회원의 관리자 회원 상세 완료 건수와 평점은 전체 기간 값이다")
  void adminDetailKeepsAllTimeValues() throws Exception {
    mockMvc
        .perform(sameOrigin(get("/api/admin/members/{id}", targetId)).session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.activity.completedAsWorker").value(40))
        .andExpect(jsonPath("$.activity.avgRating").value(3.0));
  }

  @Test
  @DisplayName("[GRD-02] 지원자 목록 sort=reliability의 정렬과 applicant.completedCount는 전체 기간 값을 쓴다")
  void applicantListKeepsAllTimeValues() throws Exception {
    long posterId = MemberFixture.insert(jdbc, encoder, "poster@farm.com", "USER", "ACTIVE");
    MockHttpSession poster = login("poster@farm.com");
    long job =
        JobFixture.insert(
            jdbc,
            posterId,
            "OPEN",
            LocalDateTime.of(2031, 3, 20, 9, 0),
            List.of(LocalDate.of(2031, 4, 6)));
    long recentOnly = MemberFixture.insert(jdbc, encoder, "recent@farm.com", "USER", "ACTIVE");
    completed(recentOnly, 2, RECENT);
    long oldOnly = MemberFixture.insert(jdbc, encoder, "old@farm.com", "USER", "ACTIVE");
    completed(oldOnly, 5, OLD);
    ApplicationFixture.insert(
        jdbc, job, recentOnly, "APPLIED", LocalDateTime.of(2031, 3, 25, 9, 0));
    ApplicationFixture.insert(jdbc, job, oldOnly, "APPLIED", LocalDateTime.of(2031, 3, 25, 10, 0));

    String body =
        mockMvc
            .perform(get("/api/jobs/{id}/applications?sort=reliability", job).session(poster))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();

    assertThat(JsonPath.<List<Number>>read(body, "$.content[*].applicant.id"))
        .extracting(Number::longValue)
        .containsExactly(oldOnly, recentOnly);
    assertThat(JsonPath.<List<Integer>>read(body, "$.content[*].applicant.completedCount"))
        .containsExactly(5, 2);
  }

  private void completed(long worker, int count, LocalDateTime finishedAt) {
    for (int i = 0; i < count; i++) {
      StatsFixture.completedApplication(jdbc, otherJobId, worker, finishedAt);
    }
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
