package com.farmlink.application;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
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
class ApplicantStatsApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long posterId;
  private long experiencedId;
  private long newcomerId;
  private LocalDate today;
  private MockHttpSession poster;
  private MockHttpSession stranger;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
    today = LocalDate.now(clock);
    posterId = MemberFixture.insert(jdbc, encoder, "poster@farm.com", "USER", "ACTIVE");
    experiencedId = MemberFixture.insert(jdbc, encoder, "exp@farm.com", "USER", "ACTIVE");
    newcomerId = MemberFixture.insert(jdbc, encoder, "new@farm.com", "USER", "ACTIVE");
    MemberFixture.insert(jdbc, encoder, "stranger@farm.com", "USER", "ACTIVE");
    poster = login("poster@farm.com");
    stranger = login("stranger@farm.com");
    seedExperienced();
  }

  @Test
  @DisplayName("[GRD-07] 지원자 2명인 공고의 지원자 목록은 각 applicant에 gradeCode, avgRating, completedCount, noShowCount90d를 채운다")
  void listFillsApplicantStats() throws Exception {
    long jobId = openJob();
    ApplicationFixture.insert(jdbc, jobId, experiencedId, "APPLIED", at(9));
    ApplicationFixture.insert(jdbc, jobId, newcomerId, "APPLIED", at(10));

    mockMvc
        .perform(get("/api/jobs/{id}/applications", jobId).session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].applicant.id").value(experiencedId))
        .andExpect(jsonPath("$.content[0].applicant.gradeCode").value("SPROUT"))
        .andExpect(jsonPath("$.content[0].applicant.avgRating").value(4.5))
        .andExpect(jsonPath("$.content[0].applicant.completedCount").value(1))
        .andExpect(jsonPath("$.content[0].applicant.noShowCount90d").value(1))
        .andExpect(jsonPath("$.content[1].applicant.id").value(newcomerId))
        .andExpect(jsonPath("$.content[1].applicant.avgRating").value(nullValue()))
        .andExpect(jsonPath("$.content[1].applicant.completedCount").value(0))
        .andExpect(jsonPath("$.content[1].applicant.noShowCount90d").value(0));
  }

  @Test
  @DisplayName("[GRD-07] 다른 회원의 OPEN 공고의 지원자 목록을 조회하면 403 FORBIDDEN이다")
  void listOfOthersOpenJobIsForbidden() throws Exception {
    long jobId = openJob();
    ApplicationFixture.insert(jdbc, jobId, experiencedId, "APPLIED", at(9));

    mockMvc
        .perform(get("/api/jobs/{id}/applications", jobId).session(stranger))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
  }

  @Test
  @DisplayName("[GRD-07] 구인자의 지원 단건 조회도 applicant에 같은 통계를 채운다")
  void singleFillsApplicantStats() throws Exception {
    long jobId = openJob();
    long applicationId = ApplicationFixture.insert(jdbc, jobId, experiencedId, "APPLIED", at(9));

    mockMvc
        .perform(get("/api/applications/{id}", applicationId).session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.applicant.avgRating").value(4.5))
        .andExpect(jsonPath("$.applicant.completedCount").value(1))
        .andExpect(jsonPath("$.applicant.noShowCount90d").value(1));
  }

  @Test
  @DisplayName("[GRD-07] 수락 응답의 applicant도 같은 통계를 채운다")
  void acceptResponseFillsApplicantStats() throws Exception {
    long jobId = openJob();
    long applicationId = ApplicationFixture.insert(jdbc, jobId, experiencedId, "APPLIED", at(9));

    mockMvc
        .perform(withToken(post("/api/applications/{id}/accept", applicationId)).session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("ACCEPTED"))
        .andExpect(jsonPath("$.applicant.avgRating").value(4.5))
        .andExpect(jsonPath("$.applicant.completedCount").value(1))
        .andExpect(jsonPath("$.applicant.noShowCount90d").value(1));
  }

  @Test
  @DisplayName("[GRD-07] 지원자 목록의 applicant 통계는 같은 회원의 프로필 조회 값과 같다")
  void listMatchesProfile() throws Exception {
    long jobId = openJob();
    ApplicationFixture.insert(jdbc, jobId, experiencedId, "APPLIED", at(9));

    String list =
        mockMvc
            .perform(get("/api/jobs/{id}/applications", jobId).session(poster))
            .andReturn()
            .getResponse()
            .getContentAsString();
    String profile =
        mockMvc
            .perform(get("/api/members/{id}/profile", experiencedId).session(stranger))
            .andReturn()
            .getResponse()
            .getContentAsString();

    assertThat(JsonPath.<Double>read(list, "$.content[0].applicant.avgRating"))
        .isEqualTo(JsonPath.<Double>read(profile, "$.avgRating"));
    assertThat(JsonPath.<Integer>read(list, "$.content[0].applicant.completedCount"))
        .isEqualTo(JsonPath.<Integer>read(profile, "$.completedCount"));
    assertThat(JsonPath.<Integer>read(list, "$.content[0].applicant.noShowCount90d"))
        .isEqualTo(JsonPath.<Integer>read(profile, "$.noShowCount90d"));
    assertThat(JsonPath.<Integer>read(profile, "$.completedCount")).isEqualTo(1);
  }

  private void seedExperienced() {
    StatsFixture.reviewOfWorker(jdbc, posterId, experiencedId, 4, reviewedAt());
    StatsFixture.reviewOfWorker(jdbc, posterId, experiencedId, 5, reviewedAt());
    long finished = StatsFixture.completedJob(jdbc, posterId, reviewedAt());
    StatsFixture.completedApplication(jdbc, finished, experiencedId, reviewedAt());
    StatsFixture.noShowOn(jdbc, posterId, experiencedId, today.minusDays(3));
  }

  private LocalDateTime reviewedAt() {
    return LocalDateTime.of(2031, 3, 30, 9, 0);
  }

  private long openJob() {
    return JobFixture.insert(
        jdbc,
        posterId,
        "OPEN",
        LocalDateTime.of(2031, 3, 20, 9, 0),
        List.of(today.plusDays(5)));
  }

  private LocalDateTime at(int hour) {
    return LocalDateTime.of(2031, 3, 25, hour, 0);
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
