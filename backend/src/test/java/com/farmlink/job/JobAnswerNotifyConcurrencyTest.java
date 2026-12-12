package com.farmlink.job;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;

class JobAnswerNotifyConcurrencyTest extends SpyBeansIntegrationTestBase {

  private static final int ROUNDS = 10;
  private static final long TIMEOUT_SECONDS = 30;

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;

  @AfterEach
  void cleanUp() {
    jdbc.update(
        "DELETE FROM notification WHERE member_id IN"
            + " (SELECT id FROM member WHERE email LIKE 'anotify-%@farm.com')");
    jdbc.update("DELETE FROM job_question");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update("DELETE FROM member WHERE email LIKE 'anotify-%@farm.com'");
  }

  @Test
  @DisplayName("[NOT-02] (E-19) 답변이 없는 문의에 구인자의 답변 두 건을 동시에 보내면 둘 다 200이고 QUESTION_ANSWERED는 한 건이다")
  void concurrentAnswersNotifyOnce() throws Exception {
    long posterId =
        MemberFixture.insert(jdbc, passwordEncoder, "anotify-poster@farm.com", "USER", "ACTIVE");
    long askerId =
        MemberFixture.insert(jdbc, passwordEncoder, "anotify-asker@farm.com", "USER", "ACTIVE");
    long jobId =
        JobFixture.insert(
            jdbc,
            posterId,
            "OPEN",
            LocalDateTime.of(2031, 3, 1, 9, 0),
            List.of(LocalDate.now(clock).plusDays(3)));
    MockHttpSession poster = login("anotify-poster@farm.com");

    for (int round = 0; round < ROUNDS; round++) {
      long questionId =
          JobQuestionFixture.insert(
              jdbc, jobId, askerId, "주차할 곳이 있나요?", LocalDateTime.of(2031, 3, 2, 9, 0));

      int[] codes = raceAnswers(jobId, questionId, poster);

      assertThat(codes).containsExactly(200, 200);
      assertThat(answeredCount(askerId)).isEqualTo(round + 1);
    }
  }

  private int answeredCount(long askerId) {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM notification WHERE member_id = ? AND type = 'QUESTION_ANSWERED'",
        Integer.class,
        askerId);
  }

  private int[] raceAnswers(long jobId, long questionId, MockHttpSession poster) throws Exception {
    CountDownLatch start = new CountDownLatch(1);
    try (var executor = Executors.newFixedThreadPool(2)) {
      Future<Integer> first = executor.submit(() -> answer(jobId, questionId, poster, start));
      Future<Integer> second = executor.submit(() -> answer(jobId, questionId, poster, start));
      start.countDown();
      return new int[] {
        first.get(TIMEOUT_SECONDS, TimeUnit.SECONDS), second.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)
      };
    }
  }

  private int answer(long jobId, long questionId, MockHttpSession poster, CountDownLatch start)
      throws Exception {
    start.await();
    return mockMvc
        .perform(
            withToken(put("/api/jobs/{id}/questions/{questionId}/answer", jobId, questionId))
                .session(poster)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"answer\":\"네, 창고 앞 공터에 세우시면 됩니다.\"}"))
        .andReturn()
        .getResponse()
        .getStatus();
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
