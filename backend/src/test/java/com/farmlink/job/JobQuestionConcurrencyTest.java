package com.farmlink.job;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;

class JobQuestionConcurrencyTest extends SpyBeansIntegrationTestBase {

  private static final int ROUNDS = 20;
  private static final long TIMEOUT_SECONDS = 30;
  private static final String ADMIN_EMAIL = "qrace-admin@farm.com";
  private static final String POSTER_EMAIL = "qrace-poster@farm.com";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;

  private volatile CountDownLatch questionInService;

  @AfterEach
  void cleanUp() {
    Mockito.reset(jobMapper);
    jdbc.update("DELETE FROM job_question");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update(
        "DELETE FROM member_history WHERE member_id IN"
            + " (SELECT id FROM member WHERE email LIKE 'qrace-%@farm.com')");
    jdbc.update("DELETE FROM member WHERE email LIKE 'qrace-%@farm.com'");
  }

  @Test
  @DisplayName("[JOB-06] 문의 등록과 질문자 정지를 동시에 보내면 둘 다 끝나고 문의는 201이거나 409 INVALID_STATE이며 교착이 없다")
  void questionVersusAskerSuspend() throws Exception {
    MemberFixture.insert(jdbc, passwordEncoder, ADMIN_EMAIL, "ADMIN", "ACTIVE");
    long posterId = MemberFixture.insert(jdbc, passwordEncoder, POSTER_EMAIL, "USER", "ACTIVE");
    long jobId =
        JobFixture.insert(
            jdbc,
            posterId,
            "OPEN",
            LocalDateTime.of(2031, 3, 1, 9, 0),
            List.of(LocalDate.now(clock).plusDays(3)));
    MockHttpSession admin = login(ADMIN_EMAIL);
    signalWhenQuestionReachesService();

    for (int round = 0; round < ROUNDS; round++) {
      String email = "qrace-asker" + round + "@farm.com";
      long askerId = MemberFixture.insert(jdbc, passwordEncoder, email, "USER", "ACTIVE");
      MockHttpSession asker = login(email);
      questionInService = new CountDownLatch(1);

      String[] results = race(jobId, asker, askerId, admin);

      assertThat(results[1]).isEqualTo("200");
      assertThat(results[0]).isIn("201", "409 INVALID_STATE");
      int rows =
          jdbc.queryForObject(
              "SELECT COUNT(*) FROM job_question WHERE asker_id = ?", Integer.class, askerId);
      assertThat(rows).isEqualTo(results[0].equals("201") ? 1 : 0);
    }
  }

  private void signalWhenQuestionReachesService() {
    doAnswer(
            invocation -> {
              CountDownLatch latch = questionInService;
              if (latch != null) {
                latch.countDown();
              }
              return Mockito.mockingDetails(invocation.getMock())
                  .getMockCreationSettings()
                  .getDefaultAnswer()
                  .answer(invocation);
            })
        .when(jobMapper)
        .findPostForShare(any());
  }

  private String[] race(long jobId, MockHttpSession asker, long askerId, MockHttpSession admin)
      throws Exception {
    try (var executor = Executors.newFixedThreadPool(2)) {
      Future<String> question =
          executor.submit(() ->
              result(
                  withToken(post("/api/jobs/{id}/questions", jobId))
                      .session(asker)
                      .contentType(MediaType.APPLICATION_JSON)
                      .content("{\"content\":\"주차할 곳이 있나요?\"}")));
      Future<String> suspend =
          executor.submit(() -> {
            assertThat(questionInService.await(TIMEOUT_SECONDS, TimeUnit.SECONDS))
                .as("문의 요청이 서비스에 들어오기 전에 정지를 보내면 경쟁이 아니다")
                .isTrue();
            return result(
                withToken(post("/api/admin/members/{id}/suspend", askerId))
                    .session(admin)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"reason\":\"허위 정보로 가입한 사실이 확인됨\"}"));
          });
      return new String[] {
        question.get(TIMEOUT_SECONDS, TimeUnit.SECONDS),
        suspend.get(2 * TIMEOUT_SECONDS, TimeUnit.SECONDS)
      };
    }
  }

  private String result(
      org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request)
      throws Exception {
    var response = mockMvc.perform(request).andReturn().getResponse();
    int code = response.getStatus();
    if (code < 300) {
      return String.valueOf(code);
    }
    String body = response.getContentAsString();
    return body.contains("\"INVALID_STATE\"") ? code + " INVALID_STATE" : code + " " + body;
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
