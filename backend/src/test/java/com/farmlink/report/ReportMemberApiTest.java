package com.farmlink.report;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.sameOrigin;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.ReportFixture;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class ReportMemberApiTest extends IntegrationTestBase {

  private static final LocalDateTime REPORTED_AT = LocalDateTime.of(2031, 3, 20, 9, 0);

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long aId;
  private long bId;
  private long cId;
  private long adminId;

  @BeforeEach
  void setUp() {
    aId = MemberFixture.insert(jdbc, encoder, "a@farm.com", "USER", "ACTIVE");
    bId = MemberFixture.insert(jdbc, encoder, "b@farm.com", "USER", "ACTIVE");
    cId = MemberFixture.insert(jdbc, encoder, "c@farm.com", "USER", "ACTIVE");
    adminId = MemberFixture.insert(jdbc, encoder, "admin@farm.com", "ADMIN", "ACTIVE");
  }

  @Test
  @DisplayName(
      "[MEM-04] (E-12) A가 B에 낸 RECEIVED 신고가 있고 진행 중 건이 없는 A와 B가 각각 본인 탈퇴하면 둘 다 204이고 신고는 RECEIVED로 남는다")
  void bothPartiesWithdrawWithReceivedReport() throws Exception {
    long reportId = ReportFixture.insert(jdbc, aId, bId, REPORTED_AT);

    withdraw(login("a@farm.com")).andExpect(status().isNoContent());
    withdraw(login("b@farm.com")).andExpect(status().isNoContent());

    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM member WHERE id IN (?, ?) AND status = 'WITHDRAWN'",
                Integer.class,
                aId,
                bId))
        .isEqualTo(2);
    assertThat(
            jdbc.queryForObject("SELECT status FROM report WHERE id = ?", String.class, reportId))
        .isEqualTo("RECEIVED");
  }

  @Test
  @DisplayName(
      "[RPT-01] A가 B를 1건, C가 A를 2건 신고했을 때 관리자가 A의 회원 상세를 보면 activity.reportsFiledCount 1, reportsReceivedCount 2다")
  void adminDetailCountsReports() throws Exception {
    ReportFixture.insert(jdbc, aId, bId, REPORTED_AT);
    ReportFixture.insertProcessed(
        jdbc, cId, aId, "DISMISSED", adminId, REPORTED_AT, REPORTED_AT.plusDays(1));
    ReportFixture.insert(jdbc, cId, aId, REPORTED_AT.plusDays(2));

    mockMvc
        .perform(sameOrigin(get("/api/admin/members/{id}", aId)).session(login("admin@farm.com")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.activity.reportsFiledCount").value(1))
        .andExpect(jsonPath("$.activity.reportsReceivedCount").value(2));
  }

  private ResultActions withdraw(MockHttpSession session) throws Exception {
    return mockMvc.perform(
        withToken(delete("/api/members/me"))
            .session(session)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"password\":\"%s\"}".formatted(PASSWORD)));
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
