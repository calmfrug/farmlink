package com.farmlink.grade;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.MemberFixture;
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
class GradeHistoryApiTest extends IntegrationTestBase {

  private static final String PATH = "/api/members/me/grade-history";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long adminId;
  private long aId;
  private long bId;

  @BeforeEach
  void setUp() {
    adminId = MemberFixture.insert(jdbc, encoder, "admin@farm.com", "ADMIN", "ACTIVE");
    aId = MemberFixture.insert(jdbc, encoder, "a@farm.com", "USER", "ACTIVE");
    bId = MemberFixture.insert(jdbc, encoder, "b@farm.com", "USER", "ACTIVE");
  }

  @Test
  @DisplayName(
      "[GRD-04] 회원 A의 MANUAL 이력 2건과 회원 B의 이력 1건이 있을 때 A가 내 등급 이력을 조회하면 A의 2건만 최신순으로 오고 changeType·reason·lockedUntil이 있다")
  void listsOwnHistoryLatestFirst() throws Exception {
    manual(aId, "SPROUT", "GOOD", "첫 지정", "2031-05-01", "2031-04-01 09:00:00");
    manual(aId, "GOOD", "BEST", "두 번째 지정", "2031-06-01", "2031-04-10 09:00:00");
    manual(bId, "SPROUT", "NORMAL", "B 지정", "2031-05-01", "2031-04-20 09:00:00");

    mockMvc
        .perform(get(PATH).session(login("a@farm.com")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(2))
        .andExpect(jsonPath("$.content.length()").value(2))
        .andExpect(jsonPath("$.content[0].beforeGrade").value("GOOD"))
        .andExpect(jsonPath("$.content[0].afterGrade").value("BEST"))
        .andExpect(jsonPath("$.content[0].changeType").value("MANUAL"))
        .andExpect(jsonPath("$.content[0].reason").value("두 번째 지정"))
        .andExpect(jsonPath("$.content[0].lockedUntil").value("2031-06-01"))
        .andExpect(jsonPath("$.content[0].createdAt").value("2031-04-10T09:00:00+09:00"))
        .andExpect(jsonPath("$.content[1].afterGrade").value("GOOD"))
        .andExpect(jsonPath("$.content[1].reason").value("첫 지정"))
        .andExpect(jsonPath("$.content[1].lockedUntil").value("2031-05-01"));
  }

  @Test
  @DisplayName("[GRD-04] 첫 쪽이 가득 차면 내 등급 이력 건수는 회원 조건을 적용한 수다")
  void historyCountAppliesMember() throws Exception {
    manual(aId, "SPROUT", "GOOD", "첫 지정", "2031-05-01", "2031-04-01 09:00:00");
    manual(aId, "GOOD", "BEST", "두 번째 지정", "2031-06-01", "2031-04-10 09:00:00");
    manual(bId, "SPROUT", "NORMAL", "B 지정", "2031-05-01", "2031-04-20 09:00:00");

    mockMvc
        .perform(get(PATH).param("size", "1").session(login("a@farm.com")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.totalElements").value(2));
  }

  @Test
  @DisplayName("[GRD-04] 이력이 없는 회원이 내 등급 이력을 조회하면 빈 content와 totalElements 0이다")
  void emptyHistory() throws Exception {
    mockMvc
        .perform(get(PATH).session(login("a@farm.com")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(0))
        .andExpect(jsonPath("$.totalElements").value(0))
        .andExpect(jsonPath("$.totalPages").value(0));
  }

  @Test
  @DisplayName("[GRD-04] ADMIN으로 로그인해 내 등급 이력을 조회하면 403 FORBIDDEN이다")
  void adminIsForbidden() throws Exception {
    mockMvc
        .perform(get(PATH).session(login("admin@farm.com")))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
  }

  @Test
  @DisplayName("[GRD-04] 로그인하지 않고 내 등급 이력을 조회하면 401 UNAUTHORIZED다")
  void anonymousIsUnauthorized() throws Exception {
    mockMvc
        .perform(get(PATH))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
  }

  private void manual(
      long memberId,
      String before,
      String after,
      String reason,
      String lockedUntil,
      String createdAt) {
    jdbc.update(
        "INSERT INTO grade_history (member_id, before_grade, after_grade, change_type, reason,"
            + " locked_until, changed_by, created_at) VALUES (?, ?, ?, 'MANUAL', ?, ?, ?, ?)",
        memberId,
        before,
        after,
        reason,
        lockedUntil,
        adminId,
        createdAt);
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
