package com.farmlink.member;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.sameOrigin;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import com.farmlink.support.StatsFixture;
import com.jayway.jsonpath.JsonPath;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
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
class AdminMemberActivityStatsApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final LocalDateTime DONE_AT = LocalDateTime.of(2031, 3, 30, 9, 0);

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long targetId;
  private long otherId;
  private LocalDate today;
  private MockHttpSession admin;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
    today = LocalDate.now(clock);
    targetId = MemberFixture.insert(jdbc, encoder, "target@farm.com", "USER", "ACTIVE");
    otherId = MemberFixture.insert(jdbc, encoder, "other@farm.com", "USER", "ACTIVE");
    MemberFixture.insert(jdbc, encoder, "admin@farm.com", "ADMIN", "ACTIVE");
    admin = login("admin@farm.com");
  }

  @Test
  @DisplayName("[GRD-07] 관리자 회원 상세의 activity 통계는 같은 데이터에서 프로필 계산과 같은 기준의 값이다")
  void activityUsesProfileRules() throws Exception {
    seed();

    mockMvc
        .perform(sameOrigin(get("/api/admin/members/{id}", targetId)).session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.activity.completedAsWorker").value(1))
        .andExpect(jsonPath("$.activity.completedAsPoster").value(1))
        .andExpect(jsonPath("$.activity.noShowDays90d").value(1))
        .andExpect(jsonPath("$.activity.avgRating").value(4.3))
        .andExpect(jsonPath("$.activity.reviewCount").value(4));
  }

  @Test
  @DisplayName(
      "[GRD-07] 관리자 회원 상세의 activity 값은 프로필 응답의 completedCount, noShowCount90d, avgRating, reviewCount와 일치한다")
  void activityMatchesProfile() throws Exception {
    seed();
    MockHttpSession viewer = login("other@farm.com");

    String detail =
        mockMvc
            .perform(sameOrigin(get("/api/admin/members/{id}", targetId)).session(admin))
            .andReturn()
            .getResponse()
            .getContentAsString();
    String profile =
        mockMvc
            .perform(get("/api/members/{id}/profile", targetId).session(viewer))
            .andReturn()
            .getResponse()
            .getContentAsString();

    int asWorker = JsonPath.read(detail, "$.activity.completedAsWorker");
    int asPoster = JsonPath.read(detail, "$.activity.completedAsPoster");
    assertThat(asWorker + asPoster).isEqualTo(JsonPath.<Integer>read(profile, "$.completedCount"));
    assertThat(JsonPath.<Integer>read(detail, "$.activity.noShowDays90d"))
        .isEqualTo(JsonPath.<Integer>read(profile, "$.noShowCount90d"));
    assertThat(JsonPath.<Double>read(detail, "$.activity.avgRating"))
        .isEqualTo(JsonPath.<Double>read(profile, "$.avgRating"));
    assertThat(JsonPath.<Integer>read(detail, "$.activity.reviewCount"))
        .isEqualTo(JsonPath.<Integer>read(profile, "$.reviewCount"));
    assertThat(asWorker + asPoster).isEqualTo(2);
  }

  private void seed() {
    StatsFixture.reviewOfWorker(jdbc, otherId, targetId, 4, DONE_AT);
    StatsFixture.reviewOfWorker(jdbc, otherId, targetId, 4, DONE_AT);
    StatsFixture.reviewOfPoster(jdbc, targetId, otherId, 4, DONE_AT);
    StatsFixture.reviewOfPoster(jdbc, targetId, otherId, 5, DONE_AT);
    long workedJob = StatsFixture.completedJob(jdbc, otherId, DONE_AT);
    StatsFixture.completedApplication(jdbc, workedJob, targetId, DONE_AT);
    long ownJob = StatsFixture.completedJob(jdbc, targetId, DONE_AT);
    StatsFixture.completedApplication(jdbc, ownJob, otherId, DONE_AT);
    StatsFixture.noShowOn(jdbc, otherId, targetId, today.minusDays(89));
    StatsFixture.noShowOn(jdbc, otherId, targetId, today.minusDays(90));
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
