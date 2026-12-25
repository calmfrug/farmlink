package com.farmlink.grade;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import com.farmlink.support.StatsFixture;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class GradeProgressApiTest extends SpyBeansIntegrationTestBase {

  private static final String PATH = "/api/members/me/grade-progress";
  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final LocalDateTime RECENT = LocalDateTime.of(2031, 3, 30, 9, 0);
  private static final LocalDateTime OLD = LocalDateTime.of(2029, 3, 30, 9, 0);
  private static final LocalDate RECENT_DAY = LocalDate.of(2031, 3, 25);

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;

  private long otherId;
  private long otherJobId;
  private long memberId;
  private int deals;

  @BeforeEach
  void setUp() {
    doReturn(NOW).when(clock).instant();
    otherId = MemberFixture.insert(jdbc, passwordEncoder, "other@farm.com", "USER", "ACTIVE");
    memberId = MemberFixture.insert(jdbc, passwordEncoder, "me@farm.com", "USER", "ACTIVE");
    MemberFixture.insert(jdbc, passwordEncoder, "admin@farm.com", "ADMIN", "ACTIVE");
    otherJobId = JobFixture.insert(jdbc, otherId, "CLOSED");
  }

  @Test
  @DisplayName(
      "[GRD-09] 1년 안 완료 5건, 평균 평점 4.2, 감점 1인 NORMAL 회원이 조회하면 실적 세 값과 NORMAL 기준 current, GOOD 기준 next, nextMet(completed false, rating true, penalty true)이 온다")
  void showsProgressTowardNext() throws Exception {
    grade("NORMAL");
    completed(5, RECENT);
    reviews(RECENT, 4, 4, 4, 4, 5);
    StatsFixture.noShowOn(jdbc, otherId, memberId, RECENT_DAY);

    progress("me@farm.com")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.gradeCode").value("NORMAL"))
        .andExpect(jsonPath("$.gradeName").value("일반"))
        .andExpect(jsonPath("$.gradeLockedUntil").doesNotExist())
        .andExpect(jsonPath("$.completedCount").value(5))
        .andExpect(jsonPath("$.avgRating").value(4.2))
        .andExpect(jsonPath("$.penalty").value(1))
        .andExpect(jsonPath("$.current.gradeCode").value("NORMAL"))
        .andExpect(jsonPath("$.current.gradeName").value("일반"))
        .andExpect(jsonPath("$.current.minCompleted").value(3))
        .andExpect(jsonPath("$.current.minRating").value(3.0))
        .andExpect(jsonPath("$.current.maxPenalty").value(2))
        .andExpect(jsonPath("$.next.gradeCode").value("GOOD"))
        .andExpect(jsonPath("$.next.gradeName").value("우수"))
        .andExpect(jsonPath("$.next.minCompleted").value(10))
        .andExpect(jsonPath("$.next.minRating").value(4.0))
        .andExpect(jsonPath("$.next.maxPenalty").value(1))
        .andExpect(jsonPath("$.nextMet.completed").value(false))
        .andExpect(jsonPath("$.nextMet.rating").value(true))
        .andExpect(jsonPath("$.nextMet.penalty").value(true));
  }

  @Test
  @DisplayName("[GRD-09] BEST 회원이 조회하면 next와 nextMet이 null이다")
  void bestHasNoNext() throws Exception {
    grade("BEST");

    progress("me@farm.com")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.current.gradeCode").value("BEST"))
        .andExpect(jsonPath("$.next").doesNotExist())
        .andExpect(jsonPath("$.nextMet").doesNotExist());
  }

  @Test
  @DisplayName("[GRD-09] 최근 1년에 받은 평가가 없는 SPROUT 회원이 조회하면 avgRating이 null이고 nextMet.rating이 true다")
  void noReviewPassesRating() throws Exception {
    progress("me@farm.com")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.avgRating").doesNotExist())
        .andExpect(jsonPath("$.next.gradeCode").value("NORMAL"))
        .andExpect(jsonPath("$.nextMet.rating").value(true));
  }

  @Test
  @DisplayName(
      "[GRD-09] 평균 평점 3.95인 회원이 조회하면 avgRating은 4.0이고 GOOD이 next일 때 nextMet.rating은 false다")
  void ratingIsJudgedBeforeRounding() throws Exception {
    grade("NORMAL");
    int[] ratings = new int[20];
    java.util.Arrays.fill(ratings, 4);
    ratings[0] = 3;
    reviews(RECENT, ratings);

    progress("me@farm.com")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.avgRating").value(4.0))
        .andExpect(jsonPath("$.next.gradeCode").value("GOOD"))
        .andExpect(jsonPath("$.nextMet.rating").value(false));
  }

  @Test
  @DisplayName("[GRD-09] 1년 밖 완료 20건과 1년 안 완료 2건이 있는 회원이 조회하면 completedCount는 2다")
  void countsOnlyLastYear() throws Exception {
    completed(20, OLD);
    completed(2, RECENT);

    progress("me@farm.com")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.completedCount").value(2));
  }

  @Test
  @DisplayName(
      "[GRD-09] 관리자가 지정한 등급이 만료 전인 회원이 조회하면 gradeLockedUntil이 있고 current·next는 지정된 등급 기준이며 실적은 지정과 무관한 값이다")
  void lockedGradeIsCurrent() throws Exception {
    grade("GOOD");
    jdbc.update("UPDATE member SET grade_locked_until = '2031-05-01' WHERE id = ?", memberId);
    completed(3, RECENT);
    reviews(RECENT, 4, 5);
    StatsFixture.noShowOn(jdbc, otherId, memberId, RECENT_DAY);

    progress("me@farm.com")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.gradeCode").value("GOOD"))
        .andExpect(jsonPath("$.gradeLockedUntil").value("2031-05-01"))
        .andExpect(jsonPath("$.current.gradeCode").value("GOOD"))
        .andExpect(jsonPath("$.next.gradeCode").value("BEST"))
        .andExpect(jsonPath("$.completedCount").value(3))
        .andExpect(jsonPath("$.avgRating").value(4.5))
        .andExpect(jsonPath("$.penalty").value(1))
        .andExpect(jsonPath("$.nextMet.completed").value(false));
  }

  @Test
  @DisplayName(
      "[GRD-09] next 등급의 min_rating과 max_penalty가 NULL이면 next.minRating·next.maxPenalty가 null이고 nextMet.rating·nextMet.penalty가 true다")
  void nullCriteriaPass() throws Exception {
    grade("NORMAL");
    jdbc.update(
        "UPDATE grade_policy SET min_rating = NULL, max_penalty = NULL WHERE grade_code = 'GOOD'");
    StatsFixture.noShowOn(jdbc, otherId, memberId, RECENT_DAY);
    StatsFixture.noShowOn(jdbc, otherId, memberId, RECENT_DAY.minusDays(1));
    reviews(RECENT, 1);

    progress("me@farm.com")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.next.gradeCode").value("GOOD"))
        .andExpect(jsonPath("$.next.minRating").doesNotExist())
        .andExpect(jsonPath("$.next.maxPenalty").doesNotExist())
        .andExpect(jsonPath("$.nextMet.rating").value(true))
        .andExpect(jsonPath("$.nextMet.penalty").value(true));
  }

  @Test
  @DisplayName("[GRD-09] 비로그인이 조회하면 401 UNAUTHORIZED이고 관리자면 403 FORBIDDEN이다")
  void anonymousAndAdminAreDenied() throws Exception {
    mockMvc
        .perform(get(PATH))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

    progress("admin@farm.com")
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
  }

  private void grade(String gradeCode) {
    jdbc.update("UPDATE member SET grade_code = ? WHERE id = ?", gradeCode, memberId);
  }

  private void completed(int count, LocalDateTime finishedAt) {
    for (int i = 0; i < count; i++) {
      long poster = MemberFixture.insertCounterpart(jdbc, "deal" + (++deals) + "@farm.com");
      long job = JobFixture.insert(jdbc, poster, "CLOSED");
      StatsFixture.completedApplication(jdbc, job, memberId, finishedAt);
    }
  }

  private void reviews(LocalDateTime createdAt, int... ratings) {
    for (int rating : ratings) {
      StatsFixture.reviewOfWorker(jdbc, otherId, memberId, rating, createdAt);
    }
  }

  private ResultActions progress(String email) throws Exception {
    return mockMvc.perform(get(PATH).session(login(email)));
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
