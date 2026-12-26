package com.farmlink.job;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
class JobPosterStatsApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final LocalDateTime REVIEWED_AT = LocalDateTime.of(2031, 3, 30, 9, 0);

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long posterId;
  private long workerId;
  private long jobId;
  private LocalDate today;
  private MockHttpSession viewer;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
    today = LocalDate.now(clock);
    posterId = MemberFixture.insert(jdbc, encoder, "poster@farm.com", "USER", "ACTIVE");
    workerId = MemberFixture.insert(jdbc, encoder, "worker@farm.com", "USER", "ACTIVE");
    MemberFixture.insert(jdbc, encoder, "viewer@farm.com", "USER", "ACTIVE");
    viewer = login("viewer@farm.com");
    jobId =
        JobFixture.insert(
            jdbc,
            posterId,
            "OPEN",
            LocalDateTime.of(2031, 3, 20, 9, 0),
            List.of(today.plusDays(5)));
  }

  @Test
  @DisplayName("[GRD-07] 평가를 받은 구인자의 OPEN 공고를 비로그인이 검색하면 posterAvgRating이 프로필의 avgRating과 같다")
  void searchPosterAvgRatingMatchesProfile() throws Exception {
    rateAndComplete();
    double profileAvg = profileOf("$.avgRating");

    mockMvc
        .perform(get("/api/jobs"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].id").value(jobId))
        .andExpect(jsonPath("$.content[0].posterAvgRating").value(profileAvg));
    assertThat(profileAvg).isEqualTo(4.3);
  }

  @Test
  @DisplayName(
      "[GRD-07] 평가를 받은 구인자의 OPEN 공고를 비로그인이 상세 조회하면 poster.avgRating과 posterAvgRating이 프로필의 avgRating과 같고 poster.completedCount가 프로필의 completedCount와 같다")
  void detailPosterStatsMatchProfile() throws Exception {
    rateAndComplete();
    double profileAvg = profileOf("$.avgRating");
    int profileCompleted = profileOf("$.completedCount");

    mockMvc
        .perform(get("/api/jobs/{id}", jobId))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.posterAvgRating").value(profileAvg))
        .andExpect(jsonPath("$.poster.avgRating").value(profileAvg))
        .andExpect(jsonPath("$.poster.completedCount").value(profileCompleted));
    assertThat(profileCompleted).isEqualTo(2);
  }

  @Test
  @DisplayName(
      "[GRD-07] 평가가 없는 구인자의 공고는 posterAvgRating과 poster.avgRating이 null이고 completedCount는 0이다")
  void posterWithoutReviews() throws Exception {
    mockMvc
        .perform(get("/api/jobs"))
        .andExpect(jsonPath("$.content[0].posterAvgRating").value(nullValue()));
    mockMvc
        .perform(get("/api/jobs/{id}", jobId))
        .andExpect(jsonPath("$.poster.avgRating").value(nullValue()))
        .andExpect(jsonPath("$.poster.completedCount").value(0));
  }

  @Test
  @DisplayName("[GRD-07] 내 공고 목록과 관리자 공고 목록의 posterAvgRating도 프로필의 avgRating과 같다")
  void mineAndAdminListsUseSameRating() throws Exception {
    rateAndComplete();
    MemberFixture.insert(jdbc, encoder, "admin@farm.com", "ADMIN", "ACTIVE");
    MockHttpSession poster = login("poster@farm.com");
    MockHttpSession admin = login("admin@farm.com");

    mockMvc
        .perform(get("/api/jobs/mine").session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].posterAvgRating").value(4.3));
    mockMvc
        .perform(get("/api/admin/jobs").param("status", "OPEN").session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].posterAvgRating").value(4.3));
  }

  private void rateAndComplete() {
    StatsFixture.reviewOfPoster(jdbc, posterId, workerId, 4, REVIEWED_AT);
    StatsFixture.reviewOfPoster(jdbc, posterId, workerId, 4, REVIEWED_AT);
    StatsFixture.reviewOfPoster(jdbc, posterId, workerId, 4, REVIEWED_AT);
    StatsFixture.reviewOfPoster(jdbc, posterId, workerId, 5, REVIEWED_AT);
    long finished = StatsFixture.completedJob(jdbc, posterId, REVIEWED_AT);
    StatsFixture.completedApplication(jdbc, finished, workerId, REVIEWED_AT);
    long workedFor = StatsFixture.completedJob(jdbc, workerId, REVIEWED_AT);
    StatsFixture.completedApplication(jdbc, workedFor, posterId, REVIEWED_AT);
  }

  private <T> T profileOf(String path) throws Exception {
    String body =
        mockMvc
            .perform(get("/api/members/{id}/profile", posterId).session(viewer))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    return JsonPath.read(body, path);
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
