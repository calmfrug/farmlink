package com.farmlink.application;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.notification.domain.NotificationType;
import com.farmlink.notification.service.NotificationService;
import com.farmlink.seeker.service.JobOfferService;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.LockTurns;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.web.servlet.MockMvc;

class ApplicationRejectSuspendConcurrencyTest extends SpyBeansIntegrationTestBase {

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM notification");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update(
        "DELETE FROM member_history WHERE member_id IN (SELECT id FROM member WHERE email LIKE"
            + " 'rs-%@farm.com')");
    jdbc.update("DELETE FROM member WHERE email LIKE 'rs-%@farm.com'");
  }

  private enum First {
    REJECT,
    SUSPEND
  }

  @ParameterizedTest(name = "먼저 잠근 쪽={0}")
  @EnumSource(First.class)
  @DisplayName(
      "[NOT-02] 같은 APPLIED 지원을 구인자 거절과 그 작업자 정지가 다투면 교착이 없고, 거절이 먼저면 작업자에게 거절 알림 1건, 정지가 먼저면 거절은 409 INVALID_STATE이고 알림이 없다 (ADR-039)")
  void rejectVersusSuspendHasNoDeadlock(First first) throws Exception {
    long posterId = MemberFixture.insert(jdbc, encoder, "rs-poster@farm.com", "USER", "ACTIVE");
    MemberFixture.insert(jdbc, encoder, "rs-admin@farm.com", "ADMIN", "ACTIVE");
    long workerId = MemberFixture.insert(jdbc, encoder, "rs-worker@farm.com", "USER", "ACTIVE");
    MockHttpSession poster = login("rs-poster@farm.com");
    MockHttpSession admin = login("rs-admin@farm.com");
    long jobId =
        JobFixture.insert(
            jdbc,
            posterId,
            "OPEN",
            LocalDateTime.of(2031, 3, 1, 9, 0),
            List.of(LocalDate.now(clock).plusDays(3)));
    long applicationId = ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED");
    LockTurns turns = new LockTurns();
    if (first == First.REJECT) {
      doAnswer(turns.holding())
          .when(AopTestUtils.<NotificationService>getUltimateTargetObject(notificationService))
          .notify(
              eq(workerId),
              eq(NotificationType.APPLICATION_REJECTED),
              eq(jobId),
              eq(applicationId),
              any());
      doAnswer(turns.arriving()).when(memberMapper).lockRowForUpdate(workerId);
    } else {
      doAnswer(turns.holding())
          .when(AopTestUtils.<JobOfferService>getUltimateTargetObject(jobOfferService))
          .cancelOfferedByMember(workerId);
      doAnswer(turns.arriving()).when(jobMapper).findPostForUpdate(jobId);
    }
    Callable<String> reject =
        call(
            post("/api/applications/{id}/reject", applicationId),
            poster,
            "{\"reason\":\"일정이 맞지 않습니다.\"}");
    Callable<String> suspend =
        call(
            post("/api/admin/members/{id}/suspend", workerId),
            admin,
            "{\"reason\":\"허위 정보로 가입한 사실이 확인됨\"}");

    boolean rejected = first == First.REJECT;
    List<String> results = rejected ? turns.run(reject, suspend) : turns.run(suspend, reject);

    assertThat(results).containsExactly("200", rejected ? "200" : "409 INVALID_STATE");
    assertThat(
            jdbc.queryForObject(
                "SELECT status FROM job_application WHERE id = ?", String.class, applicationId))
        .isEqualTo(rejected ? "REJECTED" : "CANCELED");
    assertThat(
            jdbc.queryForObject("SELECT status FROM member WHERE id = ?", String.class, workerId))
        .isEqualTo("SUSPENDED");
    assertThat(
            jdbc.queryForList(
                "SELECT type FROM notification WHERE member_id = ?", String.class, workerId))
        .isEqualTo(rejected ? List.of("APPLICATION_REJECTED") : List.of());
  }

  private Callable<String> call(
      org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder builder,
      MockHttpSession session,
      String body) {
    return () -> {
      var response =
          mockMvc
              .perform(
                  withToken(builder)
                      .session(session)
                      .contentType(MediaType.APPLICATION_JSON)
                      .content(body))
              .andReturn()
              .getResponse();
      String content = response.getContentAsString();
      return response.getStatus() == 200
          ? "200"
          : response.getStatus()
              + (content.contains("INVALID_STATE")
                  ? " INVALID_STATE"
                  : content.contains("CONFLICT_RETRY") ? " CONFLICT_RETRY" : " " + content);
    };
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
