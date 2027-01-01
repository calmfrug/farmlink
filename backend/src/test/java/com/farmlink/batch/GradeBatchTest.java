package com.farmlink.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;

import com.farmlink.batch.dto.BatchExecutionItem;
import com.farmlink.batch.service.DailyBatchLauncher;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.grade.service.GradeService;
import com.farmlink.notification.domain.NotificationType;
import com.farmlink.notification.service.NotificationService;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.BatchFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.ReviewFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import com.farmlink.support.WorkScheduleFixture;
import java.sql.Connection;
import java.sql.Date;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.IntStream;
import java.util.stream.LongStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mockito;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.test.util.AopTestUtils;

@ExtendWith(OutputCaptureExtension.class)
class GradeBatchTest extends SpyBeansIntegrationTestBase {

  private static final Clock FIXED =
      Clock.fixed(Instant.parse("2031-04-01T03:00:00Z"), ZoneId.of("Asia/Seoul"));
  private static final Clock NEXT_DAY =
      Clock.fixed(Instant.parse("2031-04-02T03:00:00Z"), ZoneId.of("Asia/Seoul"));
  private static final LocalDate TARGET = LocalDate.of(2031, 3, 31);
  private static final LocalDateTime NOW = LocalDateTime.of(2031, 4, 1, 12, 0);
  private static final LocalDateTime IN_RANGE = LocalDateTime.of(2031, 3, 31, 10, 0);
  private static final LocalDateTime DAY_END = LocalDateTime.of(2031, 4, 1, 0, 0);
  private static final LocalDateTime YEAR_START = TARGET.minusDays(364).atStartOfDay();
  private static final LocalDateTime CREATED_AT = LocalDateTime.of(2031, 3, 1, 9, 0);
  private static final LocalDateTime SETTLED_AT = LocalDateTime.of(2026, 12, 1, 9, 0);
  private static final LocalDate FAR_WORK_DATE = LocalDate.of(2031, 5, 1);
  private static final Duration WAIT = Duration.ofSeconds(20);
  private static final int MYSQL_DEADLOCK = 1213;

  @Autowired DailyBatchLauncher launcher;
  @Autowired JobRepository jobRepository;
  @Autowired ThreadPoolTaskExecutor batchTaskExecutor;
  @Autowired JdbcTemplate jdbc;

  private final JdbcTemplate root =
      new JdbcTemplate(new DriverManagerDataSource(jdbcUrl(), "root", dbPassword()));

  private long other;
  private long sharedJob;
  private int seq;

  @BeforeEach
  void setUp() {
    BatchFixture.deleteExecutionsAndStats(jdbc);
    doReturn(FIXED.instant()).when(clock).instant();
    other = MemberFixture.insert(jdbc, passwordEncoder, "grb-other@farm.com", "USER", "ACTIVE");
    sharedJob = JobFixture.insert(jdbc, other, "CLOSED", CREATED_AT, List.of(FAR_WORK_DATE));
  }

  @AfterEach
  void tearDown() {
    BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);
    Mockito.reset(spiedGradeService(), spiedNotificationService());
    BatchFixture.deleteExecutionsAndStats(jdbc);
    jdbc.update(
        "DELETE FROM notification WHERE member_id IN"
            + " (SELECT id FROM member WHERE email LIKE 'grb-%@farm.com')");
    jdbc.update("DELETE FROM review");
    jdbc.update("DELETE FROM settlement");
    jdbc.update("DELETE FROM attendance_dispute");
    jdbc.update("DELETE FROM work_schedule");
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update(
        "DELETE FROM grade_history WHERE member_id IN"
            + " (SELECT id FROM member WHERE email LIKE 'grb-%@farm.com')");
    jdbc.update(
        "DELETE FROM member_history WHERE member_id IN"
            + " (SELECT id FROM member WHERE email LIKE 'grb-%@farm.com')");
    jdbc.update("DELETE FROM member WHERE email LIKE 'grb-%@farm.com'");
  }

  @Test
  @DisplayName(
      "[GRD-02] 완료 3건, 평균 평점 3.0, 감점 2인 SPROUT 회원은 배치 실행 뒤 NORMAL이고 grade_history AUTO 1행(before SPROUT, after NORMAL, changed_by NULL, created_at Clock 시각)이 생긴다")
  void normalCriteriaPromotesWithAutoHistory() {
    long member = member("SPROUT");
    completed(member, 3);
    ratings(member, 3, 3);
    noShow(member, TARGET);
    noShow(member, TARGET.minusDays(1));

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(grade(member)).isEqualTo("NORMAL");
    assertThat(history(member))
        .singleElement()
        .satisfies(row ->
            assertThat(row)
                .containsEntry("before_grade", "SPROUT")
                .containsEntry("after_grade", "NORMAL")
                .containsEntry("change_type", "AUTO")
                .containsEntry("reason", null)
                .containsEntry("locked_until", null)
                .containsEntry("changed_by", null)
                .containsEntry("created_at", NOW));
  }

  @Test
  @DisplayName(
      "[GRD-02] 완료 2건, 평점 5.0, 감점 0인 회원은 배치 실행 뒤 SPROUT로 남고, 완료 3건인 회원은 NORMAL이다(완료 건수 경계)")
  void completedCountBoundary() {
    long two = member("SPROUT");
    completed(two, 2);
    ratings(two, 5);
    long three = member("SPROUT");
    completed(three, 3);
    ratings(three, 5);

    runAndWait(TARGET);

    assertThat(grade(three)).isEqualTo("NORMAL");
    assertThat(grade(two)).isEqualTo("SPROUT");
    assertThat(history(two)).isEmpty();
  }

  @Test
  @DisplayName("[GRD-02] 완료 3건, 평균 평점 2.9인 회원은 배치 실행 뒤 SPROUT이고, 평균 3.0인 회원은 NORMAL이다(평점 경계)")
  void ratingBoundary() {
    long low = member("SPROUT");
    completed(low, 3);
    ratings(low, 3, 3, 3, 3, 3, 3, 3, 3, 3, 2);
    long enough = member("SPROUT");
    completed(enough, 3);
    ratings(enough, 3, 3, 3, 3, 3, 3, 3, 3, 3, 3);

    runAndWait(TARGET);

    assertThat(grade(enough)).isEqualTo("NORMAL");
    assertThat(grade(low)).isEqualTo("SPROUT");
  }

  @Test
  @DisplayName("[GRD-02] 완료 3건, 평점 3.0, 감점 3인 회원은 배치 실행 뒤 SPROUT이고, 감점 2인 회원은 NORMAL이다(감점 경계)")
  void penaltyBoundary() {
    long three = member("SPROUT");
    completed(three, 3);
    ratings(three, 3);
    noShows(three, 3);
    long two = member("SPROUT");
    completed(two, 3);
    ratings(two, 3);
    noShows(two, 2);

    runAndWait(TARGET);

    assertThat(grade(two)).isEqualTo("NORMAL");
    assertThat(grade(three)).isEqualTo("SPROUT");
  }

  @Test
  @DisplayName(
      "[GRD-02] 완료 10건, 평균 평점 3.95(반올림하면 4.0), 감점 0인 회원은 배치 실행 뒤 GOOD이 아니라 NORMAL이고, 평균 4.0인 회원은 GOOD이다(반올림 전 값으로 판정)")
  void ratingIsJudgedBeforeRounding() {
    long almost = member("SPROUT");
    completed(almost, 10);
    ratings(almost, repeat(4, 19, 3));
    long exact = member("SPROUT");
    completed(exact, 10);
    ratings(exact, repeat(4, 20));

    runAndWait(TARGET);

    assertThat(grade(exact)).isEqualTo("GOOD");
    assertThat(grade(almost)).isEqualTo("NORMAL");
  }

  @Test
  @DisplayName("[GRD-02] 완료 30건, 평균 평점 4.5, 감점 0인 회원은 배치 실행 뒤 BEST다")
  void bestCriteria() {
    long member = member("SPROUT");
    completed(member, 30);
    ratings(member, 4, 5);

    runAndWait(TARGET);

    assertThat(grade(member)).isEqualTo("BEST");
  }

  @Test
  @DisplayName("[GRD-02] 완료 30건, 받은 평가 없음, 감점 0인 회원은 배치 실행 뒤 BEST다(평가가 없으면 평점 기준 통과)")
  void noReviewPassesRating() {
    long member = member("SPROUT");
    completed(member, 30);

    runAndWait(TARGET);

    assertThat(grade(member)).isEqualTo("BEST");
  }

  @Test
  @DisplayName(
      "[GRD-02] 최근 감점이 1로 늘어난 BEST 회원은 배치 실행 뒤 GOOD으로 내려가고 AUTO 이력(before BEST, after GOOD)이 남는다")
  void bestWithOnePenaltyFallsToGood() {
    long member = member("BEST");
    completed(member, 30);
    ratings(member, 5);
    noShow(member, TARGET);

    runAndWait(TARGET);

    assertThat(grade(member)).isEqualTo("GOOD");
    assertThat(history(member))
        .singleElement()
        .satisfies(row ->
            assertThat(row)
                .containsEntry("before_grade", "BEST")
                .containsEntry("after_grade", "GOOD")
                .containsEntry("change_type", "AUTO"));
  }

  @Test
  @DisplayName(
      "[GRD-02] 작업자로 COMPLETED 지원 2건과 구인자로 COMPLETED 지원이 있는 COMPLETED 공고 1건이 있는 회원은 완료 3건으로 세어 배치 실행 뒤 NORMAL이다")
  void workerAndPosterCompletionsAreSummed() {
    long member = member("SPROUT");
    completed(member, 2);
    completedPost(member, "COMPLETED");

    runAndWait(TARGET);

    assertThat(grade(member)).isEqualTo("NORMAL");
  }

  @Test
  @DisplayName(
      "[GRD-02] 같은 구인자의 공고 3건을 완료한 작업자와 같은 작업자로 공고 3건을 완료한 구인자는 완료 1건으로 세어 배치 실행 뒤 SPROUT이다")
  void repeatedCounterpartCountsOnce() {
    long worker = member("SPROUT");
    long samePoster = counterpart();
    for (int i = 0; i < 3; i++) {
      workedFor(worker, samePoster);
    }
    ratings(worker, 5);
    long poster = member("SPROUT");
    long sameWorker = counterpart();
    for (int i = 0; i < 3; i++) {
      postedFor(poster, sameWorker);
    }
    ratings(poster, 5);

    runAndWait(TARGET);

    assertThat(grade(worker)).isEqualTo("SPROUT");
    assertThat(grade(poster)).isEqualTo("SPROUT");
  }

  @Test
  @DisplayName(
      "[GRD-02] 작업자로 완료한 공고의 구인자가 완료 시각 꼭 7일 전에 가입했으면 세어 NORMAL이고, 1초 늦게 가입했으면 세지 않아 완료 2건으로 SPROUT이다")
  void newPosterCounterpartIsNotCounted() {
    long settled = member("SPROUT");
    long fresh = member("SPROUT");
    for (int i = 0; i < 2; i++) {
      workedFor(settled, counterpart());
      workedFor(fresh, counterpart());
    }
    workedFor(settled, counterpart(IN_RANGE.minusDays(7)));
    workedFor(fresh, counterpart(IN_RANGE.minusDays(7).plusSeconds(1)));
    ratings(settled, 5);
    ratings(fresh, 5);

    runAndWait(TARGET);

    assertThat(grade(settled)).isEqualTo("NORMAL");
    assertThat(grade(fresh)).isEqualTo("SPROUT");
  }

  @Test
  @DisplayName(
      "[GRD-02] 구인자로 완료한 공고의 작업자가 그 지원의 완료 시각 꼭 7일 전에 가입했으면 세어 NORMAL이고, 1초 늦게 가입했으면 세지 않아 완료 2건으로 SPROUT이다")
  void newWorkerCounterpartIsNotCounted() {
    long settled = member("SPROUT");
    long fresh = member("SPROUT");
    for (int i = 0; i < 2; i++) {
      postedFor(settled, counterpart());
      postedFor(fresh, counterpart());
    }
    postedFor(settled, counterpart(IN_RANGE.minusDays(7)));
    postedFor(fresh, counterpart(IN_RANGE.minusDays(7).plusSeconds(1)));
    ratings(settled, 5);
    ratings(fresh, 5);

    runAndWait(TARGET);

    assertThat(grade(settled)).isEqualTo("NORMAL");
    assertThat(grade(fresh)).isEqualTo("SPROUT");
  }

  @Test
  @DisplayName(
      "[GRD-02] 평가 시각 7일 전보다 늦게 가입한 회원의 평점 1은 빼어 평균 3.0으로 NORMAL이고, 꼭 7일 전에 가입한 회원의 평점 1은 넣어 평균 2.0으로 SPROUT이다")
  void newReviewerRatingIsExcluded() {
    long excluded = member("SPROUT");
    completed(excluded, 3);
    ratings(excluded, 3);
    reviewBy(counterpart(IN_RANGE.minusDays(7).plusSeconds(1)), excluded, 1);
    long included = member("SPROUT");
    completed(included, 3);
    ratings(included, 3);
    reviewBy(counterpart(IN_RANGE.minusDays(7)), included, 1);

    runAndWait(TARGET);

    assertThat(grade(excluded)).isEqualTo("NORMAL");
    assertThat(grade(included)).isEqualTo("SPROUT");
  }

  @Test
  @DisplayName("[GRD-02] 방금 가입한 계정 3개와 서로 일하고 평점 5를 주고받기만 한 회원은 배치 실행 뒤 SPROUT이다")
  void dealsAmongNewAccountsDoNotPromote() {
    long member = member("SPROUT");
    for (int i = 0; i < 3; i++) {
      long partner = counterpart(IN_RANGE.minusDays(1));
      workedFor(member, partner);
      postedFor(member, partner);
      reviewBy(partner, member, 5);
    }

    runAndWait(TARGET);

    assertThat(grade(member)).isEqualTo("SPROUT");
  }

  @Test
  @DisplayName(
      "[GRD-02] 지원이 NO_SHOW·CANCELED뿐인 COMPLETED 공고는 구인자 완료 건수에 들어가지 않아 작업자 완료 2건인 회원은 배치 실행 뒤 SPROUT이고, COMPLETED 지원이 있는 공고를 가진 회원은 NORMAL이다")
  void completedPostWithoutCompletedApplicationIsNotCounted() {
    long noCompleted = member("SPROUT");
    completed(noCompleted, 2);
    completedPost(noCompleted, "NO_SHOW", "CANCELED");
    long withCompleted = member("SPROUT");
    completed(withCompleted, 2);
    completedPost(withCompleted, "COMPLETED", "NO_SHOW");

    runAndWait(TARGET);

    assertThat(grade(withCompleted)).isEqualTo("NORMAL");
    assertThat(grade(noCompleted)).isEqualTo("SPROUT");
  }

  @Test
  @DisplayName(
      "[GRD-02] finished_at이 targetDate + 1일 00:00인 COMPLETED 지원은 완료 건수에 들어가지 않고, 그 1초 앞이면 들어간다(D의 끝 경계)")
  void finishedAtDayEndBoundary() {
    long atEnd = member("SPROUT");
    completed(atEnd, 2);
    ApplicationFixture.insertFinished(jdbc, sharedJob, atEnd, "COMPLETED", DAY_END);
    long beforeEnd = member("SPROUT");
    completed(beforeEnd, 2);
    ApplicationFixture.insertFinished(
        jdbc, sharedJob, beforeEnd, "COMPLETED", DAY_END.minusSeconds(1));

    runAndWait(TARGET);

    assertThat(grade(beforeEnd)).isEqualTo("NORMAL");
    assertThat(grade(atEnd)).isEqualTo("SPROUT");
  }

  @Test
  @DisplayName(
      "[GRD-02] created_at이 targetDate + 1일 00:00인 평점 1 평가는 평균 평점에 들어가지 않아 완료 3건, 그 전 평점 3.0인 회원은 배치 실행 뒤 NORMAL이다")
  void reviewAtDayEndIsNotCounted() {
    long member = member("SPROUT");
    completed(member, 3);
    ratings(member, 3, 3);
    review(member, 1, DAY_END);

    runAndWait(TARGET);

    assertThat(grade(member)).isEqualTo("NORMAL");
  }

  @Test
  @DisplayName(
      "[GRD-02] work_date가 D - 89인 NO_SHOW 근무와 D - 90인 NO_SHOW 근무가 있는 완료 30건 회원은 감점 1이라 배치 실행 뒤 GOOD이다(최근 90일)")
  void noShowWindowIsNinetyDays() {
    long member = member("SPROUT");
    completed(member, 30);
    noShow(member, TARGET.minusDays(89));
    noShow(member, TARGET.minusDays(90));

    runAndWait(TARGET);

    assertThat(grade(member)).isEqualTo("GOOD");
  }

  @Test
  @DisplayName(
      "[GRD-02] ACCEPTED였던 지원을 구인자가 첫 작업일 전날 00:00에 취소한 완료 30건 회원은 구인자 감점 1이라 배치 실행 뒤 GOOD이다")
  void posterCancelAtDayBeforeFirstWorkIsPenalty() {
    long member = member("SPROUT");
    completed(member, 30);
    LocalDate first = TARGET.minusDays(5);
    canceled(member, "CLOSED", first, first.minusDays(1).atStartOfDay(), "POSTER", true);

    runAndWait(TARGET);

    assertThat(grade(member)).isEqualTo("GOOD");
  }

  @Test
  @DisplayName(
      "[GRD-02] ACCEPTED였던 지원을 구인자가 첫 작업일 전날 00:00보다 1초 앞에 취소한 완료 30건 회원은 감점이 아니라 배치 실행 뒤 BEST다")
  void posterCancelBeforeDayBeforeFirstWorkIsNotPenalty() {
    long member = member("SPROUT");
    completed(member, 30);
    LocalDate first = TARGET.minusDays(5);
    canceled(
        member, "CLOSED", first, first.minusDays(1).atStartOfDay().minusSeconds(1), "POSTER", true);

    runAndWait(TARGET);

    assertThat(grade(member)).isEqualTo("BEST");
  }

  @Test
  @DisplayName(
      "[GRD-02] 공고 취소(JOB-05)로 함께 취소된 ACCEPTED 지원이 직전 취소 조건에 맞으면 구인자 감점에 들어가 완료 30건 회원은 배치 실행 뒤 GOOD이다")
  void jobCancelCountsAsPosterLateCancel() {
    long member = member("SPROUT");
    completed(member, 30);
    LocalDate first = TARGET.minusDays(5);
    canceled(member, "CANCELED", first, first.minusDays(1).atStartOfDay(), "POSTER", true);

    runAndWait(TARGET);

    assertThat(grade(member)).isEqualTo("GOOD");
  }

  @Test
  @DisplayName(
      "[GRD-02] 취소 뒤 공고 수정으로 first_work_date가 앞당겨지면 직전 취소 판정은 산정할 때의 first_work_date를 써서 완료 30건 회원은 배치 실행 뒤 GOOD이다")
  void posterLateCancelUsesCurrentFirstWorkDate() {
    long member = member("SPROUT");
    completed(member, 30);
    LocalDate firstAtCancel = TARGET.minusDays(2);
    LocalDateTime canceledAt = TARGET.minusDays(10).atTime(10, 0);
    long job = canceled(member, "CLOSED", firstAtCancel, canceledAt, "POSTER", true);
    jdbc.update("UPDATE job_post SET first_work_date = ? WHERE id = ?", TARGET.minusDays(10), job);

    runAndWait(TARGET);

    assertThat(grade(member)).isEqualTo("GOOD");
  }

  @Test
  @DisplayName(
      "[GRD-02] 작업자가 취소한 ACCEPTED 지원, APPLIED에서 구인자가 취소한 지원, SYSTEM 취소(E-14) 지원은 어느 것도 감점이 아니라 완료 30건 회원은 배치 실행 뒤 BEST다")
  void otherCancelsAreNotPenalty() {
    long member = member("SPROUT");
    completed(member, 30);
    LocalDate first = TARGET.minusDays(5);
    LocalDateTime late = first.minusDays(1).atTime(10, 0);
    canceled(member, "CLOSED", first, late, "APPLICANT", true);
    canceled(member, "CLOSED", first, late, "POSTER", false);
    canceled(member, "CLOSED", first, late, "SYSTEM", false);

    runAndWait(TARGET);

    assertThat(grade(member)).isEqualTo("BEST");
  }

  @Test
  @DisplayName(
      "[GRD-02] canceled_at이 D - 89일 00:00인 직전 취소와 D + 1일 00:00인 직전 취소 중 앞의 것만 세어 완료 30건 회원은 배치 실행 뒤 GOOD이다")
  void posterLateCancelWindow() {
    long member = member("SPROUT");
    completed(member, 30);
    canceled(
        member,
        "CLOSED",
        TARGET.minusDays(88),
        TARGET.minusDays(89).atStartOfDay(),
        "POSTER",
        true);
    canceled(member, "CLOSED", TARGET.plusDays(2), DAY_END, "POSTER", true);

    runAndWait(TARGET);

    assertThat(grade(member)).isEqualTo("GOOD");
  }

  @Test
  @DisplayName(
      "[GRD-02] (E-21) 최근 90일 안에 기각된 이의 1건과 그 노쇼 1일이 있는 완료 30건 작업자는 감점 2라 배치 실행 뒤 NORMAL이다")
  void dismissedDisputeIsWorkerPenalty() {
    long member = member("SPROUT");
    completed(member, 30);
    dispute(member, other, "DISMISSED", IN_RANGE, TARGET);

    runAndWait(TARGET);

    assertThat(grade(member)).isEqualTo("NORMAL");
  }

  @Test
  @DisplayName(
      "[GRD-02] (E-21) 최근 90일 안에 인정된 이의 1건이 있는 완료 30건 구인자는 감점 1이라 배치 실행 뒤 GOOD이고, 인정된 이의를 낸 작업자는 감점이 없어 BEST다")
  void acceptedDisputeIsPosterPenalty() {
    long poster = member("SPROUT");
    completed(poster, 30);
    long worker = member("SPROUT");
    completed(worker, 30);
    dispute(worker, poster, "ACCEPTED", IN_RANGE, TARGET.minusDays(100));

    runAndWait(TARGET);

    assertThat(grade(poster)).isEqualTo("GOOD");
    assertThat(grade(worker)).isEqualTo("BEST");
  }

  @Test
  @DisplayName(
      "[GRD-02] processed_at이 D - 89일 00:00인 진 이의는 세고 그 1초 앞과 D + 1일 00:00은 세지 않아 완료 30건 구인자는 각각 GOOD, BEST, BEST다(경계값)")
  void disputeWindowBoundary() {
    LocalDateTime windowStart = TARGET.minusDays(89).atStartOfDay();
    long atStart = member("SPROUT");
    completed(atStart, 30);
    long beforeStart = member("SPROUT");
    completed(beforeStart, 30);
    long atEnd = member("SPROUT");
    completed(atEnd, 30);
    long worker = member("SPROUT");
    dispute(worker, atStart, "ACCEPTED", windowStart, TARGET.minusDays(100));
    dispute(worker, beforeStart, "ACCEPTED", windowStart.minusSeconds(1), TARGET.minusDays(101));
    dispute(worker, atEnd, "ACCEPTED", DAY_END, TARGET.minusDays(102));

    runAndWait(TARGET);

    assertThat(grade(atStart)).isEqualTo("GOOD");
    assertThat(grade(beforeStart)).isEqualTo("BEST");
    assertThat(grade(atEnd)).isEqualTo("BEST");
  }

  @Test
  @DisplayName(
      "[GRD-02] 같은 회원이 작업자로 기각된 이의 1건과 구인자로 인정된 이의 1건이 있으면 감점 2라 완료 30건 회원은 배치 실행 뒤 NORMAL이다")
  void workerAndPosterDisputePenaltiesAreSummed() {
    long member = member("SPROUT");
    completed(member, 30);
    long worker = member("SPROUT");
    dispute(member, other, "DISMISSED", IN_RANGE, TARGET.minusDays(100));
    dispute(worker, member, "ACCEPTED", IN_RANGE, TARGET.minusDays(1));

    runAndWait(TARGET);

    assertThat(grade(member)).isEqualTo("NORMAL");
  }

  @Test
  @DisplayName(
      "[GRD-02] processed_at이 D - 89일 00:00인 진 이의는 세고 D - 90일 00:00인 진 이의는 세지 않아 완료 30건 회원은 배치 실행 뒤 GOOD이다")
  void disputeWindowIncludesDay89AndExcludesDay90() {
    long member = member("SPROUT");
    completed(member, 30);
    dispute(member, other, "DISMISSED", TARGET.minusDays(89).atStartOfDay(), TARGET.minusDays(100));
    dispute(member, other, "DISMISSED", TARGET.minusDays(90).atStartOfDay(), TARGET.minusDays(101));

    runAndWait(TARGET);

    assertThat(grade(member)).isEqualTo("GOOD");
  }

  @Test
  @DisplayName("[GRD-02] 작업자로 인정된 이의와 구인자로 기각된 이의만 있는 완료 30건 회원은 감점이 없어 배치 실행 뒤 BEST다")
  void oppositeDisputeStatusesAreNotPenalty() {
    long member = member("SPROUT");
    completed(member, 30);
    long worker = member("SPROUT");
    dispute(member, other, "ACCEPTED", IN_RANGE, TARGET);
    dispute(worker, member, "DISMISSED", IN_RANGE, TARGET.minusDays(100));

    runAndWait(TARGET);

    assertThat(grade(member)).isEqualTo("BEST");
  }

  @Test
  @DisplayName("[GRD-02] RECEIVED 이의가 있는 완료 30건 구인자와 작업자는 어느 쪽도 감점에 들지 않아 배치 실행 뒤 BEST다")
  void receivedDisputeIsNotPenalty() {
    long poster = member("SPROUT");
    completed(poster, 30);
    long worker = member("SPROUT");
    completed(worker, 30);
    dispute(worker, poster, "RECEIVED", null, TARGET.minusDays(100));

    runAndWait(TARGET);

    assertThat(grade(poster)).isEqualTo("BEST");
    assertThat(grade(worker)).isEqualTo("BEST");
  }

  @Test
  @DisplayName(
      "[GRD-02] (E-01) 자동 출근으로 ATTENDED가 된 근무만 있는 COMPLETED 지원은 완료 건수에 들어가고 감점은 0이라 완료 29건과 합쳐 배치 실행 뒤 BEST다")
  void autoAttendedCompletionCountsWithoutPenalty() {
    long member = member("SPROUT");
    completed(member, 29);
    long auto = ApplicationFixture.insertFinished(jdbc, sharedJob, member, "COMPLETED", IN_RANGE);
    WorkScheduleFixture.attended(jdbc, auto, member, TARGET.minusDays(3), "SYSTEM");

    runAndWait(TARGET);

    assertThat(grade(member)).isEqualTo("BEST");
  }

  @Test
  @DisplayName(
      "[GRD-02] 기준을 넘는 실적의 ADMIN 회원과 WITHDRAWN 회원은 배치 실행 뒤 등급과 이력이 바뀌지 않고, 같은 실적의 ACTIVE 회원은 NORMAL이다")
  void adminAndWithdrawnAreNotTargets() {
    long admin =
        MemberFixture.insert(jdbc, passwordEncoder, "grb-admin@farm.com", "ADMIN", "ACTIVE");
    long withdrawn =
        MemberFixture.insert(jdbc, passwordEncoder, "grb-withdrawn@farm.com", "USER", "WITHDRAWN");
    long active = member("SPROUT");
    for (long member : List.of(admin, withdrawn, active)) {
      completed(member, 3);
    }

    runAndWait(TARGET);

    assertThat(grade(active)).isEqualTo("NORMAL");
    assertThat(grade(admin)).isNull();
    assertThat(grade(withdrawn)).isEqualTo("SPROUT");
    assertThat(history(admin)).isEmpty();
    assertThat(history(withdrawn)).isEmpty();
  }

  @Test
  @DisplayName("[GRD-02] 기준을 넘는 실적의 SUSPENDED 회원은 배치 실행 뒤 등급이 NORMAL로 바뀐다")
  void suspendedIsTarget() {
    long member =
        MemberFixture.insert(jdbc, passwordEncoder, "grb-suspended@farm.com", "USER", "SUSPENDED");
    completed(member, 3);

    runAndWait(TARGET);

    assertThat(grade(member)).isEqualTo("NORMAL");
    assertThat(history(member)).hasSize(1);
  }

  @Test
  @DisplayName(
      "[GRD-02] 계산 결과가 현재 등급과 같은 NORMAL 회원은 배치 실행 뒤 grade_history가 생기지 않고, 등급이 바뀌는 회원은 1행이 생긴다")
  void sameGradeLeavesNoHistory() {
    long same = member("NORMAL");
    completed(same, 3);
    long changing = member("SPROUT");
    completed(changing, 3);

    runAndWait(TARGET);

    assertThat(history(changing)).hasSize(1);
    assertThat(grade(same)).isEqualTo("NORMAL");
    assertThat(history(same)).isEmpty();
  }

  @Test
  @DisplayName(
      "[GRD-02] (D53) SPROUT에서 NORMAL로 바뀌는 회원은 배치 실행 뒤 grade_history AUTO가 1행이고 member_history 행은 생기지 않는다")
  void recalculationLeavesNoMemberHistory() {
    long member = member("SPROUT");
    completed(member, 3);

    runAndWait(TARGET);

    assertThat(history(member))
        .singleElement()
        .satisfies(row -> assertThat(row).containsEntry("change_type", "AUTO"));
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM member_history WHERE member_id = ?", Integer.class, member))
        .isZero();
  }

  @Test
  @DisplayName(
      "[GRD-02] 한 번 COMPLETED된 targetDate로 다음 날 다시 실행하면 새 JobInstance가 COMPLETED이고 grade_history 행 수가 그대로다")
  void rerunDoesNotDuplicateHistory() {
    long member = member("SPROUT");
    completed(member, 3);
    JobExecution first = runAndWait(TARGET);
    assertThat(first.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(history(member)).hasSize(1);
    doReturn(NEXT_DAY.instant()).when(clock).instant();

    JobExecution second = runAndWait(TARGET);

    assertThat(second.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(second.getJobInstance().getId()).isNotEqualTo(first.getJobInstance().getId());
    assertThat(history(member)).hasSize(1);
    assertThat(grade(member)).isEqualTo("NORMAL");
  }

  @Test
  @DisplayName(
      "[GRD-03] grade_locked_until = targetDate인 관리자 지정 회원은 배치 실행 뒤 등급이 바뀌지 않고, 지정이 없는 같은 실적 회원은 NORMAL이다")
  void lockedUntilTargetDateIsSkipped() {
    long locked = member("GOOD");
    lockUntil(locked, TARGET);
    completed(locked, 3);
    long free = member("SPROUT");
    completed(free, 3);

    runAndWait(TARGET);

    assertThat(grade(free)).isEqualTo("NORMAL");
    assertThat(grade(locked)).isEqualTo("GOOD");
    assertThat(history(locked)).isEmpty();
  }

  @Test
  @DisplayName(
      "[GRD-03] grade_locked_until = targetDate - 1인 관리자 지정 GOOD 회원(지정 만료)은 배치 실행으로 NORMAL이 되고 grade_locked_until은 그대로다")
  void expiredManualGradeIsRecalculatedKeepingLockedUntil() {
    long admin =
        MemberFixture.insert(jdbc, passwordEncoder, "grb-admin@farm.com", "ADMIN", "ACTIVE");
    long member = member("GOOD");
    LocalDate expired = TARGET.minusDays(1);
    lockUntil(member, expired);
    jdbc.update(
        "INSERT INTO grade_history (member_id, before_grade, after_grade, change_type, reason,"
            + " locked_until, changed_by, created_at)"
            + " VALUES (?, 'SPROUT', 'GOOD', 'MANUAL', '우수 활동 회원으로 지정합니다.', ?, ?, ?)",
        member,
        expired,
        admin,
        CREATED_AT);
    completed(member, 3);

    runAndWait(TARGET);

    assertThat(grade(member)).isEqualTo("NORMAL");
    assertThat(lockedUntil(member)).isEqualTo(expired);
    assertThat(history(member))
        .hasSize(2)
        .last()
        .satisfies(row ->
            assertThat(row)
                .containsEntry("before_grade", "GOOD")
                .containsEntry("after_grade", "NORMAL")
                .containsEntry("change_type", "AUTO"));
  }

  @Test
  @DisplayName(
      "[GRD-03] grade_locked_until = targetDate - 1인 회원은 배치 실행에서 다시 산정되어 NORMAL이 되고 grade_locked_until 값은 그대로 남는다")
  void expiredLockIsRecalculatedAndKept() {
    long member = member("SPROUT");
    lockUntil(member, TARGET.minusDays(1));
    completed(member, 3);

    runAndWait(TARGET);

    assertThat(grade(member)).isEqualTo("NORMAL");
    assertThat(lockedUntil(member)).isEqualTo(TARGET.minusDays(1));
  }

  @Test
  @DisplayName(
      "[GRD-02] 한 chunk에 승급, 강등, 유지, 지정 만료 전 회원이 섞여 있어도 각자의 등급이 회원 한 명씩 산정한 결과와 같고, 변경된 회원만 이력 1행을 갖는다")
  void mixedChunkKeepsPerMemberOutcomes() {
    long promoted = member("SPROUT");
    completed(promoted, 3);
    ratings(promoted, 3);
    long demoted = member("BEST");
    long kept = member("SPROUT");
    long locked = member("GOOD");
    lockUntil(locked, TARGET.plusDays(1));

    runAndWait(TARGET);

    assertThat(grade(promoted)).isEqualTo("NORMAL");
    assertThat(grade(demoted)).isEqualTo("SPROUT");
    assertThat(grade(kept)).isEqualTo("SPROUT");
    assertThat(grade(locked)).isEqualTo("GOOD");
    assertThat(history(promoted)).hasSize(1);
    assertThat(history(demoted)).hasSize(1);
    assertThat(history(kept)).isEmpty();
    assertThat(history(locked)).isEmpty();
  }

  @Test
  @DisplayName("[GRD-02] 대상 회원이 여러 명이어도 등급 정책은 step에서 한 번만 읽고, 한 chunk의 회원은 한 번의 산정 호출로 처리된다")
  void policiesAreReadOnceAndChunkIsRecalculatedTogether() {
    List<Long> members = List.of(member("SPROUT"), member("SPROUT"), member("SPROUT"));

    runAndWait(TARGET);

    GradeService spied = spiedGradeService();
    Mockito.verify(spied, Mockito.times(1)).findPoliciesHighestFirst();
    Mockito.verify(spied, Mockito.times(1))
        .recalculateAll(argThat(ids -> ids.containsAll(members)), any(), any());
  }

  @Test
  @DisplayName("[GRD-02] 전체 산정의 대상 회원이 100명을 넘어도 500명까지는 한 쪽으로 읽어 산정 호출 한 번으로 처리된다 (#638)")
  void fullRecalculationHandlesMoreThanHundredMembersInOneChunk() {
    List<Long> members = IntStream.range(0, 101).mapToObj(i -> member("SPROUT")).toList();

    runAndWait(TARGET);

    GradeService spied = spiedGradeService();
    Mockito.verify(spied, Mockito.times(1))
        .recalculateAll(argThat(ids -> ids.containsAll(members)), any(), any());
    Mockito.verify(spied, Mockito.times(2))
        .findRecalculateTargets(eq(TARGET), Mockito.anyLong(), eq(500));
    Mockito.verify(spied, Mockito.times(2))
        .findRecalculateTargets(any(), Mockito.anyLong(), Mockito.anyInt());
  }

  @Test
  @DisplayName(
      "[GRD-02] 같은 청크의 한 회원 행을 다른 트랜잭션이 잡고 있고 잠금 대기 제한이 짧으면 그 회원만 건너뛰고 나머지 회원은 산정되며 회원 id와 예외 이름이 WARN 로그에 남고 STATS 이후 Step이 돌아 Job이 COMPLETED다 (ADR-092)")
  void lockWaitTimeoutSkipsMemberAndContinuesRemainingSteps(CapturedOutput output)
      throws Exception {
    long first = member("SPROUT");
    long locked = member("SPROUT");
    long third = member("SPROUT");
    for (long member : List.of(first, locked, third)) {
      completed(member, 3);
    }
    jdbc.update("UPDATE member SET phone = NULL WHERE id = ?", locked);
    Connection holder = openLockHolder();
    try {
      lockMember(holder, locked);

      JobExecution execution = runAndWait(TARGET);

      assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
      Map<String, Object> step = gradeStep(execution.getId());
      assertThat(step).containsEntry("STATUS", "COMPLETED").containsEntry("WRITE_SKIP_COUNT", 1L);
      assertThat(step.get("WRITE_COUNT")).isEqualTo((Long) step.get("READ_COUNT") - 1);
      assertThat(grade(first)).isEqualTo("NORMAL");
      assertThat(grade(third)).isEqualTo("NORMAL");
      assertThat(grade(locked)).isEqualTo("SPROUT");
      assertThat(history(locked)).isEmpty();
      assertThat(notifications(locked)).isEmpty();
      assertThat(notifications(first)).hasSize(1);
      assertThat(notifications(third)).hasSize(1);
      assertThat(BatchFixture.stepNames(jdbc, execution.getId()))
          .contains("STATS", "RESTORE_BLINDED", "PURGE_WITHDRAWN");
      assertThat(output.getOut())
          .containsPattern(
              ("WARN .*GradeSkipListener - 등급 산정을 건너뜁니다\\. memberId=%d,"
                      + " code=CannotAcquireLockException")
                  .formatted(locked))
          .containsPattern(
              "WARN .*DailyJobExecutionListener - 일 배치 Step에서 건너뛴 항목이 있습니다\\. step=GRADE, skipCount=1");
    } finally {
      rollbackAndClose(holder);
    }
  }

  @Test
  @DisplayName(
      "[GRD-02] 계산한 등급이 현재와 같은 회원의 행을 다른 트랜잭션이 잡고 있으면 그 회원을 기다리지 않아 GRADE는 COMPLETED, WRITE_SKIP_COUNT 0이고 같은 청크에서 등급이 바뀌는 회원은 산정된다 (ADR-094)")
  void unchangedMemberLockedByOtherTransactionIsNotWaitedFor() throws Exception {
    long unchanged = member("SPROUT");
    long changing = member("SPROUT");
    completed(changing, 3);
    jdbc.update("UPDATE member SET phone = NULL WHERE id = ?", unchanged);
    Connection holder = openLockHolder();
    try {
      lockMember(holder, unchanged);

      JobExecution execution = runAndWait(TARGET);

      assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
      assertThat(gradeStep(execution.getId()))
          .containsEntry("STATUS", "COMPLETED")
          .containsEntry("WRITE_SKIP_COUNT", 0L);
      assertThat(grade(changing)).isEqualTo("NORMAL");
      assertThat(history(changing)).hasSize(1);
      assertThat(grade(unchanged)).isEqualTo("SPROUT");
      assertThat(history(unchanged)).isEmpty();
    } finally {
      rollbackAndClose(holder);
    }
  }

  @Test
  @DisplayName(
      "[GRD-02] 잠금 때문에 건너뛴 회원은 잠금이 풀린 뒤 같은 targetDate로 다시 실행하면 산정되고 이력은 회원마다 1행이다 (ADR-092)")
  void skippedMemberIsRecalculatedOnNextRunAfterLockReleased() throws Exception {
    long neighbor = member("SPROUT");
    long locked = member("SPROUT");
    for (long member : List.of(neighbor, locked)) {
      completed(member, 3);
    }
    jdbc.update("UPDATE member SET phone = NULL WHERE id = ?", locked);
    Connection holder = openLockHolder();
    try {
      lockMember(holder, locked);

      JobExecution first = runAndWait(TARGET);

      assertThat(first.getStatus()).isEqualTo(BatchStatus.COMPLETED);
      assertThat(gradeStep(first.getId())).containsEntry("WRITE_SKIP_COUNT", 1L);
      assertThat(grade(neighbor)).isEqualTo("NORMAL");
      assertThat(grade(locked)).isEqualTo("SPROUT");
      assertThat(history(locked)).isEmpty();
      assertThat(notifications(locked)).isEmpty();
    } finally {
      rollbackAndClose(holder);
    }
    doReturn(NEXT_DAY.instant()).when(clock).instant();

    JobExecution second = runAndWait(TARGET);

    assertThat(second.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(grade(locked)).isEqualTo("NORMAL");
    assertThat(grade(neighbor)).isEqualTo("NORMAL");
    assertThat(history(neighbor)).hasSize(1);
    assertThat(notifications(neighbor)).hasSize(1);
    assertThat(notifications(locked)).hasSize(1);
    assertThat(history(locked))
        .singleElement()
        .satisfies(row ->
            assertThat(row)
                .containsEntry("before_grade", "SPROUT")
                .containsEntry("after_grade", "NORMAL")
                .containsEntry("change_type", "AUTO"));
  }

  @Test
  @DisplayName(
      "[GRD-02] 배치 청크와 실제로 교착해 배치가 지면 청크의 모든 회원이 산정되고 이력은 회원마다 1행이며 WRITE_SKIP_COUNT 0, Job이 COMPLETED다 (ADR-092)")
  void deadlockLoserChunkIsRecalculatedPerMember() throws Exception {
    long low = member("SPROUT");
    long high = member("SPROUT");
    assertThat(low).isLessThan(high);
    for (long member : List.of(low, high)) {
      completed(member, 3);
    }
    List<Long> weights = new ArrayList<>();
    for (int i = 0; i < 10; i++) {
      weights.add(JobFixture.insert(jdbc, other, "CLOSED", CREATED_AT, List.of(FAR_WORK_DATE)));
    }
    List<Throwable> failures = new CopyOnWriteArrayList<>();
    doAnswer(
            invocation -> {
              try {
                return invocation.callRealMethod();
              } catch (Throwable failure) {
                failures.add(failure);
                throw failure;
              }
            })
        .when(spiedGradeService())
        .recalculateAll(any(), any(), any());

    Connection holder = openLockHolder();
    try {
      changeRows(holder, weights);
      lockMember(holder, high);
      BatchExecutionItem started = launcher.run(TARGET);
      await().atMost(WAIT).until(() -> lockWaits() > 0);
      lockMember(holder, low);
      holder.rollback();
      BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);
      JobExecution execution = jobRepository.getJobExecution(started.id());

      assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
      assertThat(failures).hasSize(1);
      assertThat(failures.getFirst())
          .isInstanceOf(PessimisticLockingFailureException.class)
          .rootCause()
          .isInstanceOf(SQLException.class)
          .hasFieldOrPropertyWithValue("errorCode", MYSQL_DEADLOCK);
      assertThat(gradeStep(execution.getId()))
          .containsEntry("STATUS", "COMPLETED")
          .containsEntry("WRITE_SKIP_COUNT", 0L);
      assertThat(grade(low)).isEqualTo("NORMAL");
      assertThat(grade(high)).isEqualTo("NORMAL");
      assertThat(notifications(low)).hasSize(1);
      assertThat(notifications(high)).hasSize(1);
      assertThat(history(low))
          .singleElement()
          .satisfies(row ->
              assertThat(row)
                  .containsEntry("before_grade", "SPROUT")
                  .containsEntry("after_grade", "NORMAL")
                  .containsEntry("change_type", "AUTO"));
      assertThat(history(high))
          .singleElement()
          .satisfies(row ->
              assertThat(row)
                  .containsEntry("before_grade", "SPROUT")
                  .containsEntry("after_grade", "NORMAL")
                  .containsEntry("change_type", "AUTO"));
    } finally {
      rollbackAndClose(holder);
    }
  }

  @Test
  @DisplayName(
      "[GRD-02] recalculateAll이 BusinessException을 던지면 skip 없이 GRADE와 Job이 FAILED이고 STATS부터 PURGE_NOTIFICATIONS까지 돈다 (ADR-092, ADR-093)")
  void businessExceptionFailsStepWithoutSkip() {
    long first = member("SPROUT");
    long failing = member("SPROUT");
    long third = member("SPROUT");
    for (long member : List.of(first, failing, third)) {
      completed(member, 3);
    }
    doThrow(new BusinessException(ErrorCode.INVALID_STATE))
        .when(spiedGradeService())
        .recalculateAll(argThat(ids -> ids.contains(failing)), any(), any());

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.FAILED);
    assertThat(gradeStep(execution.getId()))
        .containsEntry("STATUS", "FAILED")
        .containsEntry("WRITE_SKIP_COUNT", 0L);
    assertThat(BatchFixture.stepNames(jdbc, execution.getId()))
        .contains(
            "STATS",
            "RESTORE_BLINDED",
            "REMIND_WORK",
            "COLLECT_WEATHER",
            "ALERT_WEATHER",
            "REENCRYPT_PHONE",
            "REENCRYPT_HISTORY_PHONE",
            "PURGE_WITHDRAWN",
            "PURGE_NOTIFICATIONS");
    assertThat(grade(first)).isEqualTo("SPROUT");
    assertThat(grade(failing)).isEqualTo("SPROUT");
    assertThat(grade(third)).isEqualTo("SPROUT");
    assertThat(history(first)).isEmpty();
    assertThat(history(failing)).isEmpty();
    assertThat(history(third)).isEmpty();
  }

  @Test
  @DisplayName(
      "[GRD-02] 잠금 예외가 나는 회원이 skip 한도 10명과 같으면 GRADE와 Job이 COMPLETED이고 WRITE_SKIP_COUNT 10이다 (ADR-092)")
  void skipLimitOfTenMembersCompletes() {
    GradeService spied = spiedGradeService();
    doReturn(LongStream.rangeClosed(1, 10).boxed().toList())
        .when(spied)
        .findRecalculateTargets(TARGET, 0L, 500);
    doReturn(List.of()).when(spied).findRecalculateTargets(TARGET, 10L, 500);
    doThrow(new CannotAcquireLockException("잠금 대기 제한 초과"))
        .when(spied)
        .recalculateAll(any(), any(), any());

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(gradeStep(execution.getId()))
        .containsEntry("STATUS", "COMPLETED")
        .containsEntry("WRITE_SKIP_COUNT", 10L);
  }

  @Test
  @DisplayName(
      "[GRD-02] 첫 청크에서 10명, 둘째 청크에서 1명이 잠금 예외가 나면 한도가 청크를 넘어 누적되어 GRADE와 Job이 FAILED이고 WRITE_SKIP_COUNT 10이며 STATS부터 PURGE_NOTIFICATIONS까지 돈다 (ADR-092, ADR-093)")
  void skipLimitExceededFailsJob(CapturedOutput output) {
    GradeService spied = spiedGradeService();
    doReturn(LongStream.rangeClosed(1, 500).boxed().toList())
        .when(spied)
        .findRecalculateTargets(TARGET, 0L, 500);
    doReturn(List.of(501L)).when(spied).findRecalculateTargets(TARGET, 500L, 500);
    doReturn(List.of()).when(spied).findRecalculateTargets(TARGET, 501L, 500);
    Set<Long> failing = new HashSet<>(LongStream.rangeClosed(1, 10).boxed().toList());
    failing.add(501L);
    doAnswer(
            invocation -> {
              List<Long> ids = invocation.getArgument(0);
              if (ids.stream().anyMatch(failing::contains)) {
                throw new CannotAcquireLockException("잠금 대기 제한 초과");
              }
              return List.of();
            })
        .when(spied)
        .recalculateAll(any(), any(), any());

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.FAILED);
    assertThat(BatchFixture.stepNames(jdbc, execution.getId()))
        .containsExactly(
            "CLOSE_RECRUITING",
            "EXPIRE_APPLICATIONS",
            "AUTO_ATTENDANCE",
            "ATTENDANCE_NOTICE",
            "COMPLETE_POSTS",
            "RETRY_EXPIRE_APPLICATIONS",
            "GRADE",
            "STATS",
            "RESTORE_BLINDED",
            "REMIND_WORK",
            "COLLECT_WEATHER",
            "ALERT_WEATHER",
            "REENCRYPT_PHONE",
            "REENCRYPT_HISTORY_PHONE",
            "PURGE_WITHDRAWN",
            "PURGE_NOTIFICATIONS");
    assertThat(gradeStep(execution.getId()))
        .containsEntry("STATUS", "FAILED")
        .containsEntry("WRITE_SKIP_COUNT", 10L);
    assertThat(output.getOut())
        .containsPattern(
            "WARN .*GradeSkipListener - 등급 산정을 건너뜁니다\\. memberId=1,"
                + " code=CannotAcquireLockException");
  }

  @Test
  @DisplayName(
      "[GRD-02] [GRD-08] 첫 산정 호출이 등급·이력·알림을 쓴 뒤 잠금 예외를 던지면 청크가 롤백되고 한 명씩 다시 처리되어 등급이 바뀌며 이력과 알림이 회원마다 1행이고 WRITE_SKIP_COUNT 0, Job이 COMPLETED다 (ADR-092)")
  void firstChunkLockFailureRollsBackAndRetriesEachMember() {
    List<Long> members = List.of(member("SPROUT"), member("SPROUT"), member("SPROUT"));
    for (long member : members) {
      completed(member, 3);
    }
    AtomicBoolean firstCall = new AtomicBoolean(true);
    doAnswer(
            invocation -> {
              Object result = invocation.callRealMethod();
              if (firstCall.getAndSet(false)) {
                throw new CannotAcquireLockException("첫 산정 호출 잠금 예외");
              }
              return result;
            })
        .when(spiedGradeService())
        .recalculateAll(any(), any(), any());

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(gradeStep(execution.getId()))
        .containsEntry("STATUS", "COMPLETED")
        .containsEntry("WRITE_SKIP_COUNT", 0L);
    for (long member : members) {
      assertThat(grade(member)).isEqualTo("NORMAL");
      assertThat(history(member))
          .singleElement()
          .satisfies(row ->
              assertThat(row)
                  .containsEntry("before_grade", "SPROUT")
                  .containsEntry("after_grade", "NORMAL")
                  .containsEntry("change_type", "AUTO"));
      assertThat(notifications(member))
          .singleElement()
          .satisfies(row -> assertThat(row).containsEntry("type", "GRADE_UP"));
    }
  }

  @Test
  @DisplayName(
      "[GRD-02] 한 회원에서 DataAccessException이 나면 skip 없이 GRADE가 FAILED이고 STATS부터 PURGE_NOTIFICATIONS까지 돈다. 정상으로 돌린 뒤 다시 실행하면 같은 JobInstance에서 GRADE만 재시작해 모든 대상이 산정되고 이력은 회원마다 1행이다")
  void dataAccessExceptionFailsAndRestartRecalculatesAll() {
    List<Long> members = List.of(member("NORMAL"), member("NORMAL"), member("NORMAL"));
    doAnswer(
            invocation -> {
              invocation.callRealMethod();
              throw new DataAccessResourceFailureException("등급 산정 DB 오류");
            })
        .when(spiedGradeService())
        .recalculateAll(argThat(ids -> ids.contains(members.get(1))), any(), any());

    JobExecution failed = runAndWait(TARGET);

    assertThat(failed.getStatus()).isEqualTo(BatchStatus.FAILED);
    assertThat(gradeStep(failed.getId()))
        .containsEntry("STATUS", "FAILED")
        .containsEntry("WRITE_SKIP_COUNT", 0L)
        .containsEntry("PROCESS_SKIP_COUNT", 0L)
        .containsEntry("READ_SKIP_COUNT", 0L);
    assertThat(BatchFixture.stepNames(jdbc, failed.getId()))
        .contains(
            "STATS",
            "RESTORE_BLINDED",
            "REMIND_WORK",
            "COLLECT_WEATHER",
            "ALERT_WEATHER",
            "REENCRYPT_PHONE",
            "REENCRYPT_HISTORY_PHONE",
            "PURGE_WITHDRAWN",
            "PURGE_NOTIFICATIONS");
    Mockito.reset(spiedGradeService());

    JobExecution restarted = runAndWait(TARGET);

    assertThat(restarted.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(restarted.getJobInstance().getId()).isEqualTo(failed.getJobInstance().getId());
    assertThat(BatchFixture.stepNames(jdbc, restarted.getId())).containsExactly("GRADE");
    assertThat(
            jdbc.queryForObject(
                "SELECT STATUS FROM BATCH_STEP_EXECUTION"
                    + " WHERE JOB_EXECUTION_ID = ? AND STEP_NAME = 'GRADE'",
                String.class,
                failed.getId()))
        .isEqualTo("FAILED");
    for (long member : members) {
      assertThat(grade(member)).isEqualTo("SPROUT");
      assertThat(history(member))
          .singleElement()
          .satisfies(row ->
              assertThat(row)
                  .containsEntry("before_grade", "NORMAL")
                  .containsEntry("after_grade", "SPROUT"));
    }
  }

  @Test
  @DisplayName("[GRD-02] 청크 크기 500보다 많은 501명의 대상 회원은 배치 실행 뒤 모두 산정되고 GRADE readCount가 대상 수와 같다")
  void moreTargetsThanChunkAreAllRecalculated() {
    List<Long> members = new ArrayList<>();
    for (int i = 0; i < 501; i++) {
      members.add(memberWithoutPassword("NORMAL"));
    }
    long targets =
        jdbc.queryForObject(
            "SELECT COUNT(*) FROM member WHERE member_type = 'USER'"
                + " AND status IN ('ACTIVE', 'SUSPENDED')"
                + " AND (grade_locked_until IS NULL OR grade_locked_until < ?)",
            Long.class,
            TARGET);

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(targets).isGreaterThanOrEqualTo(501L);
    assertThat(gradeStep(execution.getId()))
        .containsEntry("READ_COUNT", targets)
        .containsEntry("WRITE_COUNT", targets);
    for (long member : members) {
      assertThat(grade(member)).isEqualTo("SPROUT");
      assertThat(history(member)).hasSize(1);
    }
  }

  @Test
  @DisplayName(
      "[GRD-02] 완료 30건이 모두 finished_at = D - 365일인 BEST 회원은 배치 실행 뒤 SPROUT이고 AUTO 이력이 1행 생긴다")
  void completionsOlderThanOneYearDoNotCount() {
    long member = member("BEST");
    completedAt(member, 30, TARGET.minusDays(365).atTime(10, 0));

    runAndWait(TARGET);

    assertThat(grade(member)).isEqualTo("SPROUT");
    assertThat(history(member))
        .singleElement()
        .satisfies(row ->
            assertThat(row)
                .containsEntry("before_grade", "BEST")
                .containsEntry("after_grade", "SPROUT")
                .containsEntry("change_type", "AUTO"));
  }

  @Test
  @DisplayName(
      "[GRD-02] finished_at이 D - 364일 00:00인 완료 3건과 평점 3.0인 회원은 배치 실행 뒤 NORMAL이다(1년 안쪽 경계)")
  void completionAtYearStartCounts() {
    long member = member("SPROUT");
    completedAt(member, 3, YEAR_START);
    ratings(member, 3);

    runAndWait(TARGET);

    assertThat(grade(member)).isEqualTo("NORMAL");
  }

  @Test
  @DisplayName("[GRD-02] finished_at이 D - 364일 00:00보다 1초 앞인 완료 3건인 회원은 배치 실행 뒤 SPROUT다(1년 바깥 경계)")
  void completionJustBeforeYearStartDoesNotCount() {
    long member = member("NORMAL");
    completedAt(member, 3, YEAR_START.minusSeconds(1));
    ratings(member, 3);

    runAndWait(TARGET);

    assertThat(grade(member)).isEqualTo("SPROUT");
  }

  @Test
  @DisplayName("[GRD-02] 1년 안 완료 10건과 1년 밖 완료 25건, 평점 4.5, 감점 0인 회원은 배치 실행 뒤 GOOD이다(1년 안 10건만 센다)")
  void onlyRecentCompletionsAreCounted() {
    long member = member("SPROUT");
    completed(member, 10);
    completedAt(member, 25, YEAR_START.minusDays(10));
    ratings(member, 4, 5);

    runAndWait(TARGET);

    assertThat(grade(member)).isEqualTo("GOOD");
  }

  @Test
  @DisplayName("[GRD-02] 구인자로 completed_at이 1년 밖인 COMPLETED 공고 3건뿐인 NORMAL 회원은 배치 실행 뒤 SPROUT가 된다")
  void postsCompletedOlderThanOneYearDoNotCount() {
    long member = member("NORMAL");
    for (int i = 0; i < 3; i++) {
      completedPostAt(member, YEAR_START.minusSeconds(1), "COMPLETED");
    }

    runAndWait(TARGET);

    assertThat(grade(member)).isEqualTo("SPROUT");
  }

  @Test
  @DisplayName(
      "[GRD-02] 1년 안 완료 10건, 1년 밖 평점 1점 평가 5건, 1년 안 평점 5점 평가 2건인 회원은 평균 5.0으로 판정해 배치 실행 뒤 GOOD이다")
  void onlyRecentReviewsAreAveraged() {
    long member = member("SPROUT");
    completed(member, 10);
    for (int i = 0; i < 5; i++) {
      review(member, 1, YEAR_START.minusDays(1));
    }
    ratings(member, 5, 5);

    runAndWait(TARGET);

    assertThat(grade(member)).isEqualTo("GOOD");
  }

  @Test
  @DisplayName("[GRD-02] 1년 안 완료 10건에 평가가 모두 1년 밖(평균 2.0)인 회원은 평점 기준을 통과로 보아 배치 실행 뒤 GOOD이다")
  void noRecentReviewPassesRating() {
    long member = member("SPROUT");
    completed(member, 10);
    for (int i = 0; i < 3; i++) {
      review(member, 2, YEAR_START.minusDays(1));
    }

    runAndWait(TARGET);

    assertThat(grade(member)).isEqualTo("GOOD");
  }

  @Test
  @DisplayName(
      "[GRD-02] review.created_at이 D - 364일 00:00인 5점 평가와 그보다 1초 앞선 1점 평가가 있는 1년 안 완료 10건 회원은 5점만 세어 배치 실행 뒤 GOOD이다")
  void reviewYearBoundary() {
    long member = member("SPROUT");
    completed(member, 10);
    review(member, 5, YEAR_START);
    review(member, 1, YEAR_START.minusSeconds(1));

    runAndWait(TARGET);

    assertThat(grade(member)).isEqualTo("GOOD");
  }

  @Test
  @DisplayName(
      "[GRD-02] 1년 안 완료 10건에 review.created_at이 D - 364일 00:00인 1점 평가 1건뿐인 감점 0 회원은 배치 실행 뒤 SPROUT이다(평가의 1년 안쪽 경계)")
  void reviewAtYearStartCounts() {
    long member = member("GOOD");
    completed(member, 10);
    review(member, 1, YEAR_START);

    runAndWait(TARGET);

    assertThat(grade(member)).isEqualTo("SPROUT");
  }

  @Test
  @DisplayName(
      "[GRD-02] completed_at이 D - 364일 00:00인 COMPLETED 공고 3건(지원 finished_at은 1년 밖)뿐인 SPROUT 회원은 배치 실행 뒤 NORMAL이다(구인자 1년 안쪽 경계)")
  void postCompletedAtYearStartCounts() {
    long member = member("SPROUT");
    for (int i = 0; i < 3; i++) {
      long job =
          JobFixture.insert(jdbc, member, "COMPLETED", CREATED_AT, List.of(TARGET.minusDays(5)));
      jdbc.update("UPDATE job_post SET completed_at = ? WHERE id = ?", YEAR_START, job);
      ApplicationFixture.insertFinished(
          jdbc, job, counterpart(), "COMPLETED", YEAR_START.minusDays(10));
    }

    runAndWait(TARGET);

    assertThat(grade(member)).isEqualTo("NORMAL");
  }

  @Test
  @DisplayName("[GRD-02] 최근 90일 감점 1인 BEST 회원(1년 안 완료 30건)은 배치 실행 뒤 GOOD이다")
  void penaltyRuleIsUnchanged() {
    long member = member("BEST");
    completed(member, 30);
    noShow(member, TARGET.minusDays(10));

    runAndWait(TARGET);

    assertThat(grade(member)).isEqualTo("GOOD");
  }

  @Test
  @DisplayName(
      "[GRD-08] 배치로 SPROUT에서 NORMAL이 되는 회원에게 GRADE_UP 알림이 1건 생기고 문구에 \"일반\"이 있으며 jobPostId와 applicationId가 null이다")
  void gradeUpNotifiesWithNewGradeName() {
    long member = member("SPROUT");
    completed(member, 3);

    runAndWait(TARGET);

    assertThat(notifications(member))
        .singleElement()
        .satisfies(row -> {
          assertThat(row).containsEntry("type", "GRADE_UP");
          assertThat((String) row.get("message")).contains("일반");
          assertThat(row.get("job_post_id")).isNull();
          assertThat(row.get("application_id")).isNull();
        });
  }

  @Test
  @DisplayName("[GRD-08] 배치로 BEST에서 GOOD이 되는 회원에게 GRADE_DOWN 알림이 1건 생기고 문구에 \"우수\"가 있다")
  void gradeDownNotifiesWithNewGradeName() {
    long member = member("BEST");
    completed(member, 30);
    ratings(member, 5);
    noShow(member, TARGET);

    runAndWait(TARGET);

    assertThat(notifications(member))
        .singleElement()
        .satisfies(row -> {
          assertThat(row).containsEntry("type", "GRADE_DOWN");
          assertThat((String) row.get("message")).contains("우수");
        });
  }

  @Test
  @DisplayName("[GRD-08] SPROUT에서 GOOD으로 두 단계 오르는 회원에게 GRADE_UP이 1건이고 문구의 등급은 \"우수\"다")
  void twoStepsUpNotifiesOnceWithFinalGrade() {
    long member = member("SPROUT");
    completed(member, 10);
    ratings(member, 4);

    runAndWait(TARGET);

    assertThat(notifications(member))
        .singleElement()
        .satisfies(row -> {
          assertThat(row).containsEntry("type", "GRADE_UP");
          assertThat((String) row.get("message")).contains("우수");
        });
  }

  @Test
  @DisplayName("[GRD-08] 계산 결과가 현재 등급과 같은 회원에게는 배치 실행 뒤 알림이 없다")
  void unchangedGradeHasNoNotification() {
    long member = member("SPROUT");

    runAndWait(TARGET);

    assertThat(notifications(member)).isEmpty();
  }

  @Test
  @DisplayName("[GRD-08] 한 번 COMPLETED된 targetDate로 다음 날 다시 실행해도 등급 알림 수가 그대로다")
  void rerunDoesNotDuplicateNotification() {
    long member = member("SPROUT");
    completed(member, 3);
    runAndWait(TARGET);
    assertThat(notifications(member)).hasSize(1);
    doReturn(NEXT_DAY.instant()).when(clock).instant();

    runAndWait(TARGET);

    assertThat(notifications(member)).hasSize(1);
  }

  @Test
  @DisplayName(
      "[GRD-08] 등급이 바뀌는 회원에서 알림 INSERT가 DataAccessException을 던지면 그 청크의 등급 변경과 grade_history도 남지 않는다")
  void notificationFailureRollsBackGradeChange() {
    long member = member("SPROUT");
    completed(member, 3);
    doThrow(new DataAccessResourceFailureException("알림 DB 오류"))
        .when(spiedNotificationService())
        .notifyEach(eq(NotificationType.GRADE_UP), any());

    JobExecution execution = runAndWait(TARGET);

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.FAILED);
    assertThat(grade(member)).isEqualTo("SPROUT");
    assertThat(history(member)).isEmpty();
    assertThat(notifications(member)).isEmpty();
  }

  @Test
  @DisplayName(
      "[BAT-01] 한 청크의 마지막 회원 행을 다른 트랜잭션이 잡고 있으면 같은 청크의 앞 회원 행을 요청한 다른 트랜잭션이 10초 안에 잠금을 얻고, 잠긴 회원만 건너뛰어 GRADE와 Job이 COMPLETED다")
  void lockWaitDoesNotBlockOtherRequestsForEarlierMemberInChunk() throws Exception {
    long first = member("SPROUT");
    long locked = member("SPROUT");
    completed(first, 3);
    completed(locked, 3);
    jdbc.update("UPDATE member SET phone = NULL WHERE id = ?", locked);
    Connection holder = openLockHolder();
    ExecutorService requester = Executors.newSingleThreadExecutor();
    try {
      lockMember(holder, locked);
      BatchExecutionItem started = launcher.run(TARGET);
      await().atMost(WAIT).until(() -> lockWaits() > 0);
      long begin = System.nanoTime();

      Future<?> gotEarlierLock =
          requester.submit(() -> {
            try (Connection connection = openLockHolder()) {
              lockMember(connection, first);
              connection.rollback();
            }
            return null;
          });
      gotEarlierLock.get(10, TimeUnit.SECONDS);
      assertThat(Duration.ofNanos(System.nanoTime() - begin)).isLessThan(Duration.ofSeconds(10));

      BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);
      JobExecution execution = jobRepository.getJobExecution(started.id());

      assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
      assertThat(gradeStep(execution.getId()))
          .containsEntry("STATUS", "COMPLETED")
          .containsEntry("WRITE_SKIP_COUNT", 1L);
      assertThat(grade(first)).isEqualTo("NORMAL");
      assertThat(grade(locked)).isEqualTo("SPROUT");
      assertThat(history(locked)).isEmpty();
    } finally {
      rollbackAndClose(holder);
      requester.shutdownNow();
    }
  }

  private List<Map<String, Object>> notifications(long member) {
    return jdbc.queryForList(
        "SELECT type, message, job_post_id, application_id FROM notification"
            + " WHERE member_id = ? ORDER BY id",
        member);
  }

  private void completedAt(long member, int count, LocalDateTime finishedAt) {
    for (int i = 0; i < count; i++) {
      long job =
          JobFixture.insert(jdbc, counterpart(), "CLOSED", CREATED_AT, List.of(FAR_WORK_DATE));
      ApplicationFixture.insertFinished(jdbc, job, member, "COMPLETED", finishedAt);
    }
  }

  private long counterpart() {
    return counterpart(SETTLED_AT);
  }

  private long counterpart(LocalDateTime createdAt) {
    seq++;
    String email = "grb-c" + seq + "@farm.com";
    jdbc.update(
        "INSERT INTO member (email, password, name, member_type, status, grade_code, created_at,"
            + " updated_at) VALUES (?, 'unused', '김농부', 'USER', 'ACTIVE', 'SPROUT', ?, ?)",
        email,
        createdAt,
        createdAt);
    return jdbc.queryForObject("SELECT id FROM member WHERE email = ?", Long.class, email);
  }

  private void completedPostAt(long poster, LocalDateTime completedAt, String... statuses) {
    long job =
        JobFixture.insert(jdbc, poster, "COMPLETED", CREATED_AT, List.of(TARGET.minusDays(5)));
    jdbc.update("UPDATE job_post SET completed_at = ? WHERE id = ?", completedAt, job);
    long worker = counterpart();
    for (String status : statuses) {
      ApplicationFixture.insertFinished(jdbc, job, worker, status, IN_RANGE);
    }
  }

  private NotificationService spiedNotificationService() {
    return AopTestUtils.getUltimateTargetObject(notificationService);
  }

  private GradeService spiedGradeService() {
    return AopTestUtils.getUltimateTargetObject(gradeService);
  }

  private long member(String gradeCode) {
    seq++;
    long id =
        MemberFixture.insert(jdbc, passwordEncoder, "grb-m" + seq + "@farm.com", "USER", "ACTIVE");
    jdbc.update("UPDATE member SET grade_code = ? WHERE id = ?", gradeCode, id);
    return id;
  }

  private long memberWithoutPassword(String gradeCode) {
    seq++;
    jdbc.update(
        "INSERT INTO member (email, password, name, member_type, status, grade_code, created_at,"
            + " updated_at) VALUES (?, 'unused', '김농부', 'USER', 'ACTIVE', ?, ?, ?)",
        "grb-m" + seq + "@farm.com",
        gradeCode,
        CREATED_AT,
        CREATED_AT);
    return jdbc.queryForObject(
        "SELECT id FROM member WHERE email = ?", Long.class, "grb-m" + seq + "@farm.com");
  }

  private void lockUntil(long member, LocalDate lockedUntil) {
    jdbc.update("UPDATE member SET grade_locked_until = ? WHERE id = ?", lockedUntil, member);
  }

  private void workedFor(long worker, long poster) {
    long job = JobFixture.insert(jdbc, poster, "CLOSED", CREATED_AT, List.of(FAR_WORK_DATE));
    ApplicationFixture.insertFinished(jdbc, job, worker, "COMPLETED", IN_RANGE);
  }

  private void postedFor(long poster, long worker) {
    long job =
        JobFixture.insert(jdbc, poster, "COMPLETED", CREATED_AT, List.of(TARGET.minusDays(5)));
    jdbc.update("UPDATE job_post SET completed_at = ? WHERE id = ?", IN_RANGE, job);
    ApplicationFixture.insertFinished(jdbc, job, worker, "COMPLETED", IN_RANGE);
  }

  private void reviewBy(long reviewer, long member, int rating) {
    long application = ApplicationFixture.insert(jdbc, sharedJob, reviewer, "REJECTED");
    ReviewFixture.insert(jdbc, application, reviewer, member, rating, IN_RANGE);
  }

  private void completed(long member, int count) {
    completedAt(member, count, IN_RANGE);
  }

  private void ratings(long member, int... ratings) {
    for (int rating : ratings) {
      review(member, rating, IN_RANGE);
    }
  }

  private void review(long member, int rating, LocalDateTime createdAt) {
    long application = ApplicationFixture.insert(jdbc, sharedJob, other, "REJECTED");
    ReviewFixture.insert(jdbc, application, other, member, rating, createdAt);
  }

  private void noShow(long member, LocalDate workDate) {
    long application = ApplicationFixture.insert(jdbc, sharedJob, member, "NO_SHOW");
    WorkScheduleFixture.noShow(jdbc, application, member, workDate);
  }

  private void dispute(
      long worker, long poster, String status, LocalDateTime processedAt, LocalDate workDate) {
    String applicationStatus =
        switch (status) {
          case "ACCEPTED" -> "COMPLETED";
          case "RECEIVED" -> "ACCEPTED";
          default -> "NO_SHOW";
        };
    long application = ApplicationFixture.insert(jdbc, sharedJob, worker, applicationStatus);
    switch (status) {
      case "ACCEPTED" -> WorkScheduleFixture.attended(jdbc, application, worker, workDate, "ADMIN");
      case "RECEIVED" -> WorkScheduleFixture.disputedSchedule(jdbc, application, worker, workDate);
      default -> WorkScheduleFixture.noShow(jdbc, application, worker, workDate);
    }
    jdbc.update(
        "INSERT INTO attendance_dispute (schedule_id, application_id, worker_id, poster_id,"
            + " reason, no_show_at, status, created_at, processed_at)"
            + " VALUES (?, ?, ?, ?, '출근했습니다.', ?, ?, ?, ?)",
        WorkScheduleFixture.idOf(jdbc, application, workDate),
        application,
        worker,
        poster,
        CREATED_AT,
        status,
        CREATED_AT,
        processedAt);
  }

  private void noShows(long member, int count) {
    for (int i = 0; i < count; i++) {
      noShow(member, TARGET.minusDays(i));
    }
  }

  private void completedPost(long poster, String... applicationStatuses) {
    long job =
        JobFixture.insert(jdbc, poster, "COMPLETED", CREATED_AT, List.of(TARGET.minusDays(5)));
    jdbc.update("UPDATE job_post SET completed_at = ? WHERE id = ?", IN_RANGE, job);
    long worker = counterpart();
    for (String status : applicationStatuses) {
      ApplicationFixture.insertFinished(jdbc, job, worker, status, IN_RANGE);
    }
  }

  private long canceled(
      long poster,
      String jobStatus,
      LocalDate firstWorkDate,
      LocalDateTime canceledAt,
      String canceledBy,
      boolean wasAccepted) {
    long job = JobFixture.insert(jdbc, poster, jobStatus, CREATED_AT, List.of(firstWorkDate));
    long application = ApplicationFixture.insert(jdbc, job, other, "CANCELED");
    jdbc.update(
        "UPDATE job_application SET canceled_by = ?, canceled_at = ?, accepted_at = ?"
            + " WHERE id = ?",
        canceledBy,
        canceledAt,
        wasAccepted ? CREATED_AT : null,
        application);
    return job;
  }

  private static int[] repeat(int rating, int times, int... rest) {
    return IntStream.concat(IntStream.generate(() -> rating).limit(times), IntStream.of(rest))
        .toArray();
  }

  private Connection openLockHolder() throws SQLException {
    Connection connection = DriverManager.getConnection(jdbcUrl(), dbUsername(), dbPassword());
    connection.setAutoCommit(false);
    return connection;
  }

  private void lockMember(Connection connection, long memberId) throws SQLException {
    try (PreparedStatement statement =
        connection.prepareStatement("SELECT id FROM member WHERE id = ? FOR UPDATE")) {
      statement.setLong(1, memberId);
      try (ResultSet result = statement.executeQuery()) {
        assertThat(result.next()).isTrue();
      }
    }
  }

  private void changeRows(Connection connection, List<Long> jobIds) throws SQLException {
    try (PreparedStatement statement =
        connection.prepareStatement(
            "UPDATE job_post SET title = CONCAT(title, '!') WHERE id = ?")) {
      for (long jobId : jobIds) {
        statement.setLong(1, jobId);
        statement.executeUpdate();
      }
    }
  }

  private void rollbackAndClose(Connection connection) {
    try {
      connection.rollback();
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    } finally {
      try {
        connection.close();
      } catch (SQLException e) {
        throw new IllegalStateException(e);
      }
    }
  }

  private int lockWaits() {
    return root.queryForObject(
        "SELECT COUNT(*) FROM performance_schema.data_lock_waits", Integer.class);
  }

  private JobExecution runAndWait(LocalDate targetDate) {
    BatchExecutionItem item = launcher.run(targetDate);
    BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);
    JobExecution execution = jobRepository.getJobExecution(item.id());
    assertThat(execution).as("run이 시작한 JobExecution").isNotNull();
    return execution;
  }

  private String grade(long member) {
    return jdbc.queryForObject("SELECT grade_code FROM member WHERE id = ?", String.class, member);
  }

  private LocalDate lockedUntil(long member) {
    Date value =
        jdbc.queryForObject(
            "SELECT grade_locked_until FROM member WHERE id = ?", Date.class, member);
    return value == null ? null : value.toLocalDate();
  }

  private List<Map<String, Object>> history(long member) {
    return jdbc.queryForList(
        "SELECT before_grade, after_grade, change_type, reason, locked_until, changed_by,"
            + " created_at FROM grade_history WHERE member_id = ? ORDER BY id",
        member);
  }

  private Map<String, Object> gradeStep(long executionId) {
    return jdbc.queryForMap(
        "SELECT STATUS, READ_COUNT, WRITE_COUNT, READ_SKIP_COUNT, PROCESS_SKIP_COUNT,"
            + " WRITE_SKIP_COUNT FROM BATCH_STEP_EXECUTION"
            + " WHERE JOB_EXECUTION_ID = ? AND STEP_NAME = 'GRADE'",
        executionId);
  }
}
