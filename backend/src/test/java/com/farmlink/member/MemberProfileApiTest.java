package com.farmlink.member;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import com.farmlink.support.StatsFixture;
import java.time.Instant;
import java.time.LocalDateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class MemberProfileApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long viewerId;
  private long targetId;
  private MockHttpSession viewer;

  @BeforeEach
  void setUp() throws Exception {
    Mockito.doReturn(NOW).when(clock).instant();
    viewerId = MemberFixture.insert(jdbc, encoder, "viewer@farm.com", "USER", "ACTIVE");
    targetId = MemberFixture.insert(jdbc, encoder, "target@farm.com", "USER", "ACTIVE");
    MemberFixture.insert(jdbc, encoder, "admin@farm.com", "ADMIN", "ACTIVE");
    viewer = login("viewer@farm.com");
  }

  @Test
  @DisplayName("[GRD-07] 받은 평가가 없으면 프로필의 avgRating은 null이고 reviewCount는 0이다")
  void noReviews() throws Exception {
    mockMvc
        .perform(get("/api/members/{id}/profile", targetId).session(viewer))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(targetId))
        .andExpect(jsonPath("$.avgRating").value(nullValue()))
        .andExpect(jsonPath("$.reviewCount").value(0))
        .andExpect(jsonPath("$.completedCount").value(0))
        .andExpect(jsonPath("$.noShowCount90d").value(0));
  }

  @Test
  @DisplayName("[GRD-07] [PRV-02] 프로필은 가린 이름과 등급, 평균 평점, 평가 수를 돌려준다")
  void returnsSummary() throws Exception {
    StatsFixture.reviewOfWorker(jdbc, viewerId, targetId, 4, LocalDateTime.of(2031, 3, 30, 9, 0));
    StatsFixture.reviewOfWorker(jdbc, viewerId, targetId, 5, LocalDateTime.of(2031, 3, 30, 9, 0));

    mockMvc
        .perform(get("/api/members/{id}/profile", targetId).session(viewer))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("김*부"))
        .andExpect(jsonPath("$.gradeCode").value("SPROUT"))
        .andExpect(jsonPath("$.gradeName").isNotEmpty())
        .andExpect(jsonPath("$.avgRating").value(4.5))
        .andExpect(jsonPath("$.reviewCount").value(2));
  }

  @Test
  @DisplayName("[GRD-07] ADMIN 회원 id와 없는 id의 프로필은 404 NOT_FOUND다")
  void adminAndMissingAreNotFound() throws Exception {
    long adminId =
        jdbc.queryForObject("SELECT id FROM member WHERE email = 'admin@farm.com'", Long.class);

    mockMvc
        .perform(get("/api/members/{id}/profile", adminId).session(viewer))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    mockMvc
        .perform(get("/api/members/{id}/profile", Long.MAX_VALUE).session(viewer))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName("[GRD-07] 탈퇴 상태로 비식별한 회원의 프로필은 200이고 name이 탈퇴회원이다")
  void withdrawnMemberShowsPlaceholderName() throws Exception {
    jdbc.update(
        "UPDATE member SET status = 'WITHDRAWN', name = '탈퇴회원', phone = NULL,"
            + " email = CONCAT('withdrawn_', id, '@deleted.local') WHERE id = ?",
        targetId);

    mockMvc
        .perform(get("/api/members/{id}/profile", targetId).session(viewer))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("탈퇴회원"));
  }

  @Test
  @DisplayName("[GRD-07] 프로필 응답에는 email과 phone 필드가 없다")
  void hasNoContactFields() throws Exception {
    mockMvc
        .perform(get("/api/members/{id}/profile", targetId).session(viewer))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(targetId))
        .andExpect(jsonPath("$.email").doesNotExist())
        .andExpect(jsonPath("$.phone").doesNotExist());
  }

  @Test
  @DisplayName("[GRD-07] ADMIN이 프로필을 조회하면 403 FORBIDDEN이다")
  void adminIsForbidden() throws Exception {
    MockHttpSession admin = login("admin@farm.com");

    mockMvc
        .perform(get("/api/members/{id}/profile", targetId).session(admin))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
  }

  @Test
  @DisplayName("[GRD-07] 비로그인이 프로필을 조회하면 401 UNAUTHORIZED다")
  void anonymousIsUnauthorized() throws Exception {
    mockMvc
        .perform(get("/api/members/{id}/profile", targetId))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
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
