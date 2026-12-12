package com.farmlink.settlement;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SettlementFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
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
class SettlementNotificationApiTest extends SpyBeansIntegrationTestBase {

  private static final String TITLE = "사과 수확 일손";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long posterId;
  private long workerId;
  private long jobId;
  private long applicationId;

  @BeforeEach
  void setUp() {
    posterId = MemberFixture.insert(jdbc, encoder, "poster@farm.com", "USER", "ACTIVE");
    workerId = MemberFixture.insert(jdbc, encoder, "worker@farm.com", "USER", "ACTIVE");
    jobId =
        JobFixture.insert(
            jdbc,
            posterId,
            "OPEN",
            LocalDateTime.of(2031, 3, 1, 9, 0),
            List.of(LocalDate.of(2031, 4, 2)));
    applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "COMPLETED");
  }

  @Test
  @DisplayName(
      "[NOT-02] UNPAID 정산을 구인자가 지급 완료로 표시하면 작업자에게 SETTLEMENT_PAID가 한 건 생기고 applicationId가 그 지원 id다")
  void paidNotifiesWorker() throws Exception {
    long id =
        SettlementFixture.insert(jdbc, applicationId, posterId, workerId, 120000, 1, "UNPAID");

    mockMvc.perform(paid(id)).andExpect(status().isOk());

    List<Map<String, Object>> rows = notifications(workerId);
    assertThat(rows).hasSize(1);
    assertThat(rows.get(0))
        .containsEntry("type", "SETTLEMENT_PAID")
        .containsEntry("job_post_id", jobId)
        .containsEntry("application_id", applicationId);
    assertThat((String) rows.get(0).get("message")).contains(TITLE);
    assertThat(notifications(posterId)).isEmpty();
  }

  @Test
  @DisplayName("[NOT-02] 이미 PAID인 정산의 지급 완료가 409 INVALID_STATE이면 알림이 생기지 않는다")
  void alreadyPaidCreatesNothing() throws Exception {
    long id = SettlementFixture.insert(jdbc, applicationId, posterId, workerId, 120000, 1, "PAID");

    mockMvc
        .perform(paid(id))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));

    assertThat(notifications(workerId)).isEmpty();
    assertThat(notifications(posterId)).isEmpty();
  }

  private List<Map<String, Object>> notifications(long memberId) {
    return jdbc.queryForList(
        "SELECT type, message, job_post_id, application_id FROM notification WHERE member_id = ?",
        memberId);
  }

  private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder paid(long id)
      throws Exception {
    return withToken(post("/api/settlements/{id}/paid", id)).session(login());
  }

  private MockHttpSession login() throws Exception {
    return (MockHttpSession)
        mockMvc
            .perform(
                withToken(post("/api/auth/login"))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        "{\"email\":\"poster@farm.com\",\"password\":\"%s\"}".formatted(PASSWORD)))
            .andExpect(status().isOk())
            .andReturn()
            .getRequest()
            .getSession(false);
  }
}
