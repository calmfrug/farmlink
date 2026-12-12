package com.farmlink.job;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.JobFixture;
import com.farmlink.support.JobQuestionFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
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
  private static final String ASKER_EMAIL = "qrace-asker@farm.com";

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;

  private volatile CountDownLatch questionInService;
  private volatile CountDownLatch answerInService;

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

  @Test
  @DisplayName("[JOB-07] 같은 문의에 구인자 답변과 질문자 삭제를 동시에 보내면 답변 200·삭제 409이거나 삭제 204·답변 404다")
  void answerVersusAskerDelete() throws Exception {
    long posterId = MemberFixture.insert(jdbc, passwordEncoder, POSTER_EMAIL, "USER", "ACTIVE");
    long askerId = MemberFixture.insert(jdbc, passwordEncoder, ASKER_EMAIL, "USER", "ACTIVE");
    long jobId =
        JobFixture.insert(
            jdbc,
            posterId,
            "OPEN",
            LocalDateTime.of(2031, 3, 1, 9, 0),
            List.of(LocalDate.now(clock).plusDays(3)));
    MockHttpSession poster = login(POSTER_EMAIL);
    MockHttpSession asker = login(ASKER_EMAIL);
    signalWhenAnswerReachesService();

    for (int round = 0; round < ROUNDS; round++) {
      long questionId =
          JobQuestionFixture.insert(
              jdbc, jobId, askerId, "주차할 곳이 있나요?", LocalDateTime.of(2031, 3, 2, 9, 0));
      answerInService = new CountDownLatch(1);

      String[] results = raceAnswer(jobId, questionId, poster, asker);

      int rows =
          jdbc.queryForObject(
              "SELECT COUNT(*) FROM job_question WHERE id = ?", Integer.class, questionId);
      if (results[0].equals("200")) {
        assertThat(results[1]).isEqualTo("409 INVALID_STATE");
        assertThat(rows).isEqualTo(1);
      } else {
        assertThat(results[0]).isEqualTo("404 NOT_FOUND");
        assertThat(results[1]).isEqualTo("204");
        assertThat(rows).isZero();
      }
    }
  }

  @Test
  @DisplayName(
      "[JOB-07] 답변 요청이 문의를 읽은 뒤 UPDATE 전에 질문자 삭제가 끝나면 삭제 204·답변 404 NOT_FOUND이고 문의가 남지 않는다")
  void askerDeleteBetweenAnswerReadAndUpdate() throws Exception {
    long posterId = MemberFixture.insert(jdbc, passwordEncoder, POSTER_EMAIL, "USER", "ACTIVE");
    long askerId = MemberFixture.insert(jdbc, passwordEncoder, ASKER_EMAIL, "USER", "ACTIVE");
    long jobId =
        JobFixture.insert(
            jdbc,
            posterId,
            "OPEN",
            LocalDateTime.of(2031, 3, 1, 9, 0),
            List.of(LocalDate.now(clock).plusDays(3)));
    long questionId =
        JobQuestionFixture.insert(
            jdbc, jobId, askerId, "주차할 곳이 있나요?", LocalDateTime.of(2031, 3, 2, 9, 0));
    MockHttpSession poster = login(POSTER_EMAIL);
    MockHttpSession asker = login(ASKER_EMAIL);
    CountDownLatch answerBeforeUpdate = new CountDownLatch(1);
    CountDownLatch deleteDone = new CountDownLatch(1);
    AtomicReference<Thread> answerThread = new AtomicReference<>();
    doAnswer(
            invocation -> {
              if (Thread.currentThread() == answerThread.get()
                  && answerBeforeUpdate.getCount() > 0) {
                answerBeforeUpdate.countDown();
                assertThat(deleteDone.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();
              }
              return invocation.callRealMethod();
            })
        .when(clock)
        .instant();

    try (var executor = Executors.newFixedThreadPool(2)) {
      Future<String> answer =
          executor.submit(() -> {
            answerThread.set(Thread.currentThread());
            return result(
                withToken(put("/api/jobs/{id}/questions/{questionId}/answer", jobId, questionId))
                    .session(poster)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"answer\":\"네, 창고 앞 공터에 세우시면 됩니다.\"}"));
          });
      Future<String> remove =
          executor.submit(() -> {
            assertThat(answerBeforeUpdate.await(TIMEOUT_SECONDS, TimeUnit.SECONDS))
                .as("답변 요청이 UPDATE 직전에 멈추지 않으면 순서를 고정할 수 없다")
                .isTrue();
            try {
              return result(
                  withToken(delete("/api/jobs/{id}/questions/{questionId}", jobId, questionId))
                      .session(asker));
            } finally {
              deleteDone.countDown();
            }
          });

      assertThat(remove.get(2 * TIMEOUT_SECONDS, TimeUnit.SECONDS)).isEqualTo("204");
      assertThat(answer.get(2 * TIMEOUT_SECONDS, TimeUnit.SECONDS)).isEqualTo("404 NOT_FOUND");
    }
    int rows =
        jdbc.queryForObject(
            "SELECT COUNT(*) FROM job_question WHERE id = ?", Integer.class, questionId);
    assertThat(rows).isZero();
  }

  private void signalWhenAnswerReachesService() {
    doAnswer(
            invocation -> {
              CountDownLatch latch = answerInService;
              if (latch != null) {
                latch.countDown();
              }
              return Mockito.mockingDetails(invocation.getMock())
                  .getMockCreationSettings()
                  .getDefaultAnswer()
                  .answer(invocation);
            })
        .when(jobMapper)
        .findViewRow(any());
  }

  private String[] raceAnswer(
      long jobId, long questionId, MockHttpSession poster, MockHttpSession asker) throws Exception {
    try (var executor = Executors.newFixedThreadPool(2)) {
      Future<String> answer =
          executor.submit(() ->
              result(
                  withToken(put("/api/jobs/{id}/questions/{questionId}/answer", jobId, questionId))
                      .session(poster)
                      .contentType(MediaType.APPLICATION_JSON)
                      .content("{\"answer\":\"네, 창고 앞 공터에 세우시면 됩니다.\"}")));
      Future<String> remove =
          executor.submit(() -> {
            assertThat(answerInService.await(TIMEOUT_SECONDS, TimeUnit.SECONDS))
                .as("답변 요청이 서비스에 들어오기 전에 삭제를 보내면 경쟁이 아니다")
                .isTrue();
            return result(
                withToken(delete("/api/jobs/{id}/questions/{questionId}", jobId, questionId))
                    .session(asker));
          });
      return new String[] {
        answer.get(TIMEOUT_SECONDS, TimeUnit.SECONDS),
        remove.get(2 * TIMEOUT_SECONDS, TimeUnit.SECONDS)
      };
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
    if (body.contains("\"INVALID_STATE\"")) {
      return code + " INVALID_STATE";
    }
    return body.contains("\"NOT_FOUND\"") ? code + " NOT_FOUND" : code + " " + body;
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
