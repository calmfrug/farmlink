package com.farmlink.review;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.ReviewFixture;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class ReviewCreateApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long posterId;
  private long workerId;
  private LocalDate today;
  private MockHttpSession worker;
  private MockHttpSession poster;
  private MockHttpSession stranger;
  private MockHttpSession admin;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
    today = LocalDate.now(clock);
    posterId = MemberFixture.insert(jdbc, encoder, "poster@farm.com", "USER", "ACTIVE");
    workerId = MemberFixture.insert(jdbc, encoder, "worker@farm.com", "USER", "ACTIVE");
    MemberFixture.insert(jdbc, encoder, "stranger@farm.com", "USER", "ACTIVE");
    MemberFixture.insert(jdbc, encoder, "admin@farm.com", "ADMIN", "ACTIVE");
    worker = login("worker@farm.com");
    poster = login("poster@farm.com");
    stranger = login("stranger@farm.com");
    admin = login("admin@farm.com");
  }

  @Test
  @DisplayName("[REV-01] COMPLETED 지원을 구인자가 rating 5로 평가하면 201이고 reviewee는 작업자다")
  void posterReviewsWorker() throws Exception {
    long applicationId = finished("COMPLETED", today.minusDays(1));

    review(applicationId, poster, "{\"rating\":5,\"comment\":\"성실합니다.\"}")
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.applicationId").value(applicationId))
        .andExpect(jsonPath("$.reviewerId").value(posterId))
        .andExpect(jsonPath("$.reviewerName").value("김농부"))
        .andExpect(jsonPath("$.rating").value(5))
        .andExpect(jsonPath("$.comment").value("성실합니다."))
        .andExpect(jsonPath("$.createdAt").value("2031-04-01T12:00:00+09:00"));

    assertThat(reviewRow(applicationId, posterId))
        .containsEntry("reviewee_id", workerId)
        .containsEntry("rating", 5);
  }

  @Test
  @DisplayName("[REV-01] COMPLETED 지원을 작업자가 평가하면 201이고 reviewee는 구인자다")
  void workerReviewsPoster() throws Exception {
    long applicationId = finished("COMPLETED", today.minusDays(1));

    review(applicationId, worker, "{\"rating\":4}")
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.reviewerId").value(workerId))
        .andExpect(jsonPath("$.rating").value(4))
        .andExpect(jsonPath("$.comment").doesNotExist());

    assertThat(reviewRow(applicationId, workerId)).containsEntry("reviewee_id", posterId);
  }

  @Test
  @DisplayName("[REV-01] 같은 회원이 이미 평가했으면 다시 평가할 때 409 DUPLICATE이고 평가는 1건이다")
  void duplicateIsConflict() throws Exception {
    long applicationId = finished("COMPLETED", today.minusDays(1));
    review(applicationId, worker, "{\"rating\":4}").andExpect(status().isCreated());

    review(applicationId, worker, "{\"rating\":1}")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("DUPLICATE"));

    assertThat(reviewCount(applicationId)).isEqualTo(1);
    assertThat(reviewRow(applicationId, workerId)).containsEntry("rating", 4);
  }

  @Test
  @DisplayName("[REV-01] (E-07) NO_SHOW 지원을 구인자가 평가하면 201이다")
  void posterReviewsNoShow() throws Exception {
    long applicationId = finished("NO_SHOW", today.minusDays(1));

    review(applicationId, poster, "{\"rating\":1}")
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.reviewerId").value(posterId));

    assertThat(reviewRow(applicationId, posterId)).containsEntry("reviewee_id", workerId);
  }

  @Test
  @DisplayName("[REV-01] (E-07) NO_SHOW 지원(기한 안)을 작업자가 평가하면 403 FORBIDDEN이고 평가는 없다")
  void workerCannotReviewNoShow() throws Exception {
    long applicationId = finished("NO_SHOW", today.minusDays(1));

    review(applicationId, worker, "{\"rating\":5}")
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));

    assertThat(reviewCount(applicationId)).isZero();
  }

  @Test
  @DisplayName("[REV-01] (E-07) finished_at 날짜 + 14일이 오늘인 COMPLETED 지원을 평가하면 201이다 (경계, D8)")
  void lastDayOfWindow() throws Exception {
    long applicationId = finished("COMPLETED", today.minusDays(14));

    review(applicationId, worker, "{\"rating\":3}").andExpect(status().isCreated());

    assertThat(reviewCount(applicationId)).isEqualTo(1);
  }

  @Test
  @DisplayName("[REV-01] (E-07) finished_at 날짜 + 15일이 오늘이면 409 REVIEW_WINDOW_CLOSED이고 평가는 없다 (경계)")
  void dayAfterWindow() throws Exception {
    long applicationId = finished("COMPLETED", today.minusDays(15));

    review(applicationId, worker, "{\"rating\":3}")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("REVIEW_WINDOW_CLOSED"));

    assertThat(reviewCount(applicationId)).isZero();
  }

  @Test
  @DisplayName("[REV-01] 지원 당사자가 아닌 USER가 COMPLETED 지원을 평가하면 403 FORBIDDEN이고 평가는 없다")
  void strangerIsForbidden() throws Exception {
    long applicationId = finished("COMPLETED", today.minusDays(1));

    review(applicationId, stranger, "{\"rating\":5}")
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));

    assertThat(reviewCount(applicationId)).isZero();
  }

  @Test
  @DisplayName("[REV-01] (D12) 작성자가 SUSPENDED인 공고의 지원을 당사자가 아닌 USER가 평가하면 404 NOT_FOUND다")
  void strangerOnHiddenJobIsNotFound() throws Exception {
    long applicationId = finished("COMPLETED", today.minusDays(1));
    jdbc.update("UPDATE member SET status = 'SUSPENDED' WHERE id = ?", posterId);

    review(applicationId, stranger, "{\"rating\":5}")
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName("[REV-01] rating이 0, 6이면 400 INVALID_INPUT이고 field는 rating이며 평가는 없다")
  void ratingOutOfRange() throws Exception {
    long applicationId = finished("COMPLETED", today.minusDays(1));

    for (String rating : List.of("0", "6")) {
      review(applicationId, worker, "{\"rating\":%s}".formatted(rating))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
          .andExpect(jsonPath("$.fieldErrors[0].field").value("rating"))
          .andExpect(jsonPath("$.fieldErrors[0].message").value("별점을 골라 주세요."));
    }

    assertThat(reviewCount(applicationId)).isZero();
  }

  @Test
  @DisplayName("[REV-01] rating이 없으면 400 INVALID_INPUT이고 field는 rating이다")
  void ratingMissing() throws Exception {
    long applicationId = finished("COMPLETED", today.minusDays(1));

    review(applicationId, worker, "{\"comment\":\"좋음\"}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("rating"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value("별점을 골라 주세요."));
  }

  @Test
  @DisplayName(
      "[REV-01] (D163) rating이 정수가 아닌 값(3.5, \"abc\")이면 400 INVALID_INPUT이고 fieldErrors는 빈 배열이다")
  void ratingNotInteger() throws Exception {
    long applicationId = finished("COMPLETED", today.minusDays(1));

    for (String rating : List.of("3.5", "\"abc\"")) {
      review(applicationId, worker, "{\"rating\":%s}".formatted(rating))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
          .andExpect(jsonPath("$.fieldErrors").isEmpty());
    }

    assertThat(reviewCount(applicationId)).isZero();
  }

  @Test
  @DisplayName("[REV-01] comment가 501자이면 400 INVALID_INPUT이고 field는 comment이며, 500자는 201이다")
  void commentTooLong() throws Exception {
    long applicationId = finished("COMPLETED", today.minusDays(1));

    review(applicationId, worker, "{\"rating\":5,\"comment\":\"%s\"}".formatted("가".repeat(501)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("comment"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value("평가 내용은 500자 이하로 입력해 주세요."));
    assertThat(reviewCount(applicationId)).isZero();

    review(applicationId, worker, "{\"rating\":5,\"comment\":\"%s\"}".formatted("가".repeat(500)))
        .andExpect(status().isCreated());
  }

  @Test
  @DisplayName("[REV-01] ADMIN이 조회할 수 없는 공고의 지원을 평가해도 403 FORBIDDEN이고 평가는 없다")
  void adminIsForbidden() throws Exception {
    long applicationId = finished("PENDING", "COMPLETED", today.minusDays(1));

    review(applicationId, admin, "{\"rating\":5}")
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));

    assertThat(reviewCount(applicationId)).isZero();
  }

  @Test
  @DisplayName("[REV-01] 없는 지원 id를 평가하면 404 NOT_FOUND다 (판정 1)")
  void unknownApplication() throws Exception {
    review(999_999L, worker, "{\"rating\":5}")
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName("[REV-01] 당사자가 아닌 USER가 ACCEPTED 지원을 평가하면 403 FORBIDDEN이다 (판정 2가 3보다 앞)")
  void permissionBeforeState() throws Exception {
    long applicationId = finished("ACCEPTED", null);

    review(applicationId, stranger, "{\"rating\":5}")
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
  }

  @Test
  @DisplayName(
      "[REV-01] (E-07) finished_at 날짜 + 15일이 오늘인 NO_SHOW 지원을 작업자가 평가하면 403 FORBIDDEN이다 (판정 4가 5보다 앞)")
  void noShowForbiddenBeforeWindow() throws Exception {
    long applicationId = finished("NO_SHOW", today.minusDays(15));

    review(applicationId, worker, "{\"rating\":5}")
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
  }

  @Test
  @DisplayName(
      "[REV-01] (E-07) 이미 평가했고 finished_at 날짜 + 15일이 오늘인 COMPLETED 지원을 다시 평가하면 409 REVIEW_WINDOW_CLOSED다 (판정 5가 6보다 앞)")
  void windowBeforeDuplicate() throws Exception {
    long applicationId = finished("COMPLETED", today.minusDays(15));
    ReviewFixture.insert(
        jdbc, applicationId, workerId, posterId, 4, LocalDateTime.of(2031, 3, 17, 9, 0));

    review(applicationId, worker, "{\"rating\":5}")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("REVIEW_WINDOW_CLOSED"));
  }

  private long finished(String status, LocalDate finishedDate) {
    return finished("OPEN", status, finishedDate);
  }

  private long finished(String jobStatus, String status, LocalDate finishedDate) {
    long jobId =
        JobFixture.insert(
            jdbc,
            posterId,
            jobStatus,
            LocalDateTime.of(2031, 1, 1, 9, 0),
            List.of(today.minusDays(20)));
    if (finishedDate == null) {
      return ApplicationFixture.insert(jdbc, jobId, workerId, status);
    }
    return ApplicationFixture.insertFinished(
        jdbc, jobId, workerId, status, finishedDate.atTime(18, 0));
  }

  private int reviewCount(long applicationId) {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM review WHERE application_id = ?", Integer.class, applicationId);
  }

  private Map<String, Object> reviewRow(long applicationId, long reviewerId) {
    return jdbc.queryForMap(
        "SELECT reviewee_id, rating FROM review WHERE application_id = ? AND reviewer_id = ?",
        applicationId,
        reviewerId);
  }

  private ResultActions review(long applicationId, MockHttpSession session, String body)
      throws Exception {
    return mockMvc.perform(
        withToken(post("/api/applications/{id}/reviews", applicationId))
            .session(session)
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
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
