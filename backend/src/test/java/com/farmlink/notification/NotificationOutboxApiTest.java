package com.farmlink.notification;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.time.Instant;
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
class NotificationOutboxApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long posterId;
  private long workerId;
  private long worker2Id;
  private long worker3Id;
  private long askerId;
  private LocalDate today;
  private MockHttpSession poster;
  private MockHttpSession asker;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
    today = LocalDate.now(clock);
    posterId = MemberFixture.insert(jdbc, encoder, "outbox-poster@farm.com", "USER", "ACTIVE");
    workerId = MemberFixture.insert(jdbc, encoder, "outbox-worker@farm.com", "USER", "ACTIVE");
    worker2Id = MemberFixture.insert(jdbc, encoder, "outbox-worker2@farm.com", "USER", "ACTIVE");
    worker3Id = MemberFixture.insert(jdbc, encoder, "outbox-worker3@farm.com", "USER", "ACTIVE");
    askerId = MemberFixture.insert(jdbc, encoder, "outbox-asker@farm.com", "USER", "ACTIVE");
    poster = login("outbox-poster@farm.com");
    asker = login("outbox-asker@farm.com");
  }

  @Test
  @DisplayName("[NOT-04] 외부 종류인 지원 수락을 처리하면 알림 한 행과 outbox 한 행(PENDING, 시도 0)이 생긴다")
  void acceptCreatesNotificationAndOutbox() throws Exception {
    long jobId = job("OPEN", 3, 0);
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED");

    mockMvc
        .perform(withToken(post("/api/applications/{id}/accept", applicationId)).session(poster))
        .andExpect(status().isOk());

    Map<String, Object> notification =
        jdbc.queryForMap(
            "SELECT id, member_id, type FROM notification WHERE member_id = ?", workerId);
    assertThat(notification)
        .containsEntry("member_id", workerId)
        .containsEntry("type", "APPLICATION_ACCEPTED");
    List<Map<String, Object>> outbox =
        jdbc.queryForList(
            "SELECT notification_id, member_id, type, status, attempt_count FROM notification_outbox"
                + " WHERE notification_id = ?",
            notification.get("id"));
    assertThat(outbox)
        .singleElement()
        .satisfies(row ->
            assertThat(row)
                .containsEntry("member_id", workerId)
                .containsEntry("type", "APPLICATION_ACCEPTED")
                .containsEntry("status", "PENDING")
                .containsEntry("attempt_count", 0));
  }

  @Test
  @DisplayName("[NOT-04] 외부가 아닌 종류인 문의 등록을 처리하면 알림은 생기고 outbox는 없다")
  void questionCreatesNotificationWithoutOutbox() throws Exception {
    long jobId = job("OPEN", 3, 0);

    mockMvc
        .perform(
            withToken(post("/api/jobs/{id}/questions", jobId))
                .session(asker)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"content\":\"주차할 곳이 있나요?\"}"))
        .andExpect(status().isCreated());

    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM notification WHERE member_id = ? AND type = 'QUESTION_RECEIVED'",
                Integer.class,
                posterId))
        .isEqualTo(1);
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM notification_outbox WHERE member_id = ?",
                Integer.class,
                posterId))
        .isZero();
  }

  @Test
  @DisplayName(
      "[NOT-04] 공고 취소로 작업자 세 명이 받는 JOB_CANCELED 알림과 outbox 세 행이 notification_id로 같은 회원·종류로 이어진다")
  void jobCancelCreatesThreeLinkedOutboxRows() throws Exception {
    long jobId = job("OPEN", 3, 0);
    ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED");
    ApplicationFixture.insert(jdbc, jobId, worker2Id, "APPLIED");
    ApplicationFixture.insert(jdbc, jobId, worker3Id, "APPLIED");

    mockMvc
        .perform(
            withToken(post("/api/jobs/{id}/cancel", jobId))
                .session(poster)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"비가 와서 취소합니다.\"}"))
        .andExpect(status().isOk());

    List<Map<String, Object>> rows =
        jdbc.queryForList(
            "SELECT o.notification_id, o.member_id, o.type, n.member_id AS notification_member,"
                + " n.type AS notification_type"
                + " FROM notification_outbox o"
                + " JOIN notification n ON n.id = o.notification_id"
                + " ORDER BY o.member_id");
    assertThat(rows).hasSize(3);
    for (Map<String, Object> row : rows) {
      assertThat(row)
          .containsEntry("type", "JOB_CANCELED")
          .containsEntry("notification_type", "JOB_CANCELED");
      assertThat(row.get("member_id")).isEqualTo(row.get("notification_member"));
    }
    assertThat(rows)
        .extracting(row -> row.get("member_id"))
        .containsExactlyInAnyOrder(workerId, worker2Id, worker3Id);
  }

  private long job(String status, int headcount, int acceptedCount) {
    long jobId =
        JobFixture.insert(
            jdbc, posterId, status, LocalDateTime.of(2031, 3, 1, 9, 0), List.of(today.plusDays(3)));
    jdbc.update("UPDATE job_post SET headcount = ? WHERE id = ?", headcount, jobId);
    jdbc.update(
        "UPDATE job_post_date SET accepted_count = ? WHERE job_post_id = ?", acceptedCount, jobId);
    return jobId;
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
