package com.farmlink.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;

import com.farmlink.batch.dto.BatchExecutionItem;
import com.farmlink.batch.service.DailyBatchLauncher;
import com.farmlink.grade.dto.GradeChangeResult;
import com.farmlink.grade.service.GradeService;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.BatchFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.ReviewFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import com.farmlink.support.WorkScheduleFixture;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.BiConsumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mockito;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.test.util.AopTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@ExtendWith(OutputCaptureExtension.class)
class GradeIncrementalBatchTest extends SpyBeansIntegrationTestBase {

  private static final ZoneId ZONE = ZoneId.of("Asia/Seoul");
  private static final LocalDate FIRST = LocalDate.of(2031, 3, 31);
  private static final LocalDate SECOND = FIRST.plusDays(1);
  private static final LocalDate SUNDAY = LocalDate.of(2031, 4, 6);
  private static final LocalDateTime OLD = FIRST.minusDays(200).atTime(10, 0);
  private static final LocalDateTime BEFORE_FIRST_RUN = SECOND.atTime(2, 0);
  private static final LocalDateTime YEAR_EDGE = FIRST.minusDays(364).atStartOfDay();
  private static final LocalDate PENALTY_EDGE = FIRST.minusDays(89);
  private static final LocalDate FAR_WORK_DATE = LocalDate.of(2031, 5, 1);

  @Autowired DailyBatchLauncher launcher;
  @Autowired JobRepository jobRepository;
  @Autowired ThreadPoolTaskExecutor batchTaskExecutor;
  @Autowired PlatformTransactionManager transactionManager;
  @Autowired JdbcTemplate jdbc;

  private long other;
  private long sharedJob;
  private int seq;

  @BeforeEach
  void setUp() {
    BatchFixture.deleteExecutionsAndStats(jdbc);
    noonAfter(FIRST);
    other = MemberFixture.insert(jdbc, passwordEncoder, "grb-other@farm.com", "USER", "ACTIVE");
    sharedJob = JobFixture.insert(jdbc, other, "CLOSED", OLD, List.of(FAR_WORK_DATE));
  }

  @AfterEach
  void tearDown() {
    BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);
    Mockito.reset(spiedGradeService());
    BatchFixture.deleteExecutionsAndStats(jdbc);
    jdbc.update(
        "UPDATE grade_policy SET updated_at = '2026-01-01' WHERE updated_at > '2031-01-01'");
    jdbc.update(
        "DELETE FROM notification WHERE member_id IN"
            + " (SELECT id FROM member WHERE email LIKE 'grb-%@farm.com')");
    for (String table :
        List.of(
            "review",
            "settlement",
            "attendance_dispute",
            "work_schedule",
            "job_application_date",
            "job_application",
            "job_post_date",
            "job_post")) {
      jdbc.update("DELETE FROM " + table);
    }
    jdbc.update(
        "DELETE FROM grade_history WHERE member_id IN"
            + " (SELECT id FROM member WHERE email LIKE 'grb-%@farm.com')");
    jdbc.update("DELETE FROM member WHERE email LIKE 'grb-%@farm.com'");
  }

  record Change(
      String name,
      BiConsumer<GradeIncrementalBatchTest, Long> before,
      BiConsumer<GradeIncrementalBatchTest, Long> after,
      String firstGrade,
      String secondGrade) {
    @Override
    public String toString() {
      return name;
    }
  }

  static Stream<Change> changes() {
    LocalDateTime inSecond = SECOND.atTime(18, 0);
    return Stream.of(
        new Change(
            "작업자 완료가 들어온다",
            (t, m) -> t.completed(m, 2, OLD),
            (t, m) -> t.completed(m, 1, BEFORE_FIRST_RUN),
            "SPROUT",
            "NORMAL"),
        new Change(
            "작업자 완료가 1년 창에서 빠진다",
            (t, m) -> {
              t.completed(m, 2, OLD);
              t.completed(m, 1, YEAR_EDGE);
            },
            (t, m) -> {},
            "NORMAL",
            "SPROUT"),
        new Change(
            "구인자 완료가 들어온다",
            (t, m) -> t.completed(m, 2, OLD),
            (t, m) -> t.completedPost(m, inSecond),
            "SPROUT",
            "NORMAL"),
        new Change(
            "구인자 완료가 1년 창에서 빠진다",
            (t, m) -> {
              t.completed(m, 2, OLD);
              t.completedPost(m, YEAR_EDGE);
            },
            (t, m) -> {},
            "NORMAL",
            "SPROUT"),
        new Change(
            "평가가 들어온다",
            (t, m) -> t.completed(m, 3, OLD),
            (t, m) -> t.review(m, 1, inSecond),
            "NORMAL",
            "SPROUT"),
        new Change(
            "평가가 1년 창에서 빠진다",
            (t, m) -> {
              t.completed(m, 3, OLD);
              t.review(m, 1, YEAR_EDGE);
            },
            (t, m) -> {},
            "SPROUT",
            "NORMAL"),
        new Change(
            "지난 실행 전에 처리한 오늘 노쇼가 90일 창에 들어온다",
            (t, m) -> {
              t.completed(m, 3, OLD);
              t.noShows(m, 2);
              t.noShow(m, SECOND, BEFORE_FIRST_RUN);
            },
            (t, m) -> {},
            "NORMAL",
            "SPROUT"),
        new Change(
            "앞 날짜 근무를 뒤늦게 노쇼로 처리한다",
            (t, m) -> {
              t.completed(m, 3, OLD);
              t.noShows(m, 2);
            },
            (t, m) -> t.noShow(m, FIRST.minusDays(5), inSecond),
            "NORMAL",
            "SPROUT"),
        new Change(
            "노쇼가 90일 창에서 빠진다",
            (t, m) -> {
              t.completed(m, 3, OLD);
              t.noShows(m, 2);
              t.noShow(m, PENALTY_EDGE, PENALTY_EDGE.atTime(18, 0));
            },
            (t, m) -> {},
            "SPROUT",
            "NORMAL"),
        new Change(
            "노쇼에 이의를 내 감점이 사라진다",
            (t, m) -> {
              t.completed(m, 3, OLD);
              t.noShows(m, 3);
            },
            (t, m) -> t.fileDispute(m, inSecond),
            "SPROUT",
            "NORMAL"),
        new Change(
            "작업자가 진 이의가 들어온다",
            (t, m) -> {
              t.completed(m, 3, OLD);
              t.noShows(m, 2);
            },
            (t, m) -> t.lostDispute(m, t.other, "DISMISSED", inSecond),
            "NORMAL",
            "SPROUT"),
        new Change(
            "작업자가 진 이의가 90일 창에서 빠진다",
            (t, m) -> {
              t.completed(m, 3, OLD);
              t.noShows(m, 2);
              t.lostDispute(m, t.other, "DISMISSED", PENALTY_EDGE.atTime(9, 0));
            },
            (t, m) -> {},
            "SPROUT",
            "NORMAL"),
        new Change(
            "구인자가 진 이의가 들어온다",
            (t, m) -> {
              t.completed(m, 3, OLD);
              t.noShows(m, 2);
            },
            (t, m) -> t.lostDispute(t.other, m, "ACCEPTED", inSecond),
            "NORMAL",
            "SPROUT"),
        new Change(
            "구인자가 진 이의가 90일 창에서 빠진다",
            (t, m) -> {
              t.completed(m, 3, OLD);
              t.noShows(m, 2);
              t.lostDispute(t.other, m, "ACCEPTED", PENALTY_EDGE.atTime(9, 0));
            },
            (t, m) -> {},
            "SPROUT",
            "NORMAL"),
        new Change(
            "구인자 직전 취소가 들어온다",
            (t, m) -> {
              t.completed(m, 3, OLD);
              t.noShows(m, 2);
            },
            (t, m) -> t.lateCancel(m, SECOND.plusDays(1), inSecond),
            "NORMAL",
            "SPROUT"),
        new Change(
            "구인자 직전 취소가 90일 창에서 빠진다",
            (t, m) -> {
              t.completed(m, 3, OLD);
              t.noShows(m, 2);
              t.lateCancel(m, PENALTY_EDGE, PENALTY_EDGE.atTime(9, 0));
            },
            (t, m) -> {},
            "SPROUT",
            "NORMAL"),
        new Change(
            "취소가 있던 공고의 첫 작업일이 바뀐다",
            (t, m) -> {
              t.completed(m, 3, OLD);
              t.noShows(m, 2);
              t.lateCancel(m, FAR_WORK_DATE, FIRST.minusDays(10).atTime(9, 0));
            },
            (t, m) ->
                t.jdbc.update(
                    "UPDATE job_post SET first_work_date = ?, updated_at = ? WHERE poster_id = ?",
                    FIRST.minusDays(9),
                    inSecond,
                    m),
            "NORMAL",
            "SPROUT"),
        new Change(
            "등급 고정이 풀린다",
            (t, m) ->
                t.jdbc.update(
                    "UPDATE member SET grade_code = 'BEST', grade_locked_until = ? WHERE id = ?",
                    FIRST,
                    m),
            (t, m) -> {},
            "BEST",
            "SPROUT"));
  }

  @ParameterizedTest(name = "[GRD-02] {0}: 증분 실행의 등급이 전체 재계산과 같다")
  @MethodSource("changes")
  @DisplayName("[GRD-02] 지난 실행 뒤 실적이 바뀐 회원을 다음 날 증분 실행이 다시 산정하고 전체 재계산과 결과가 같다")
  void changedMemberIsRecalculated(Change change) {
    member("SPROUT");
    long member = member("SPROUT");
    change.before().accept(this, member);
    run(FIRST);
    assertThat(grade(member)).isEqualTo(change.firstGrade());

    change.after().accept(this, member);
    noonAfter(SECOND);
    long execution = run(SECOND);

    assertThat(grade(member)).isEqualTo(change.secondGrade());
    assertThat(readCount(execution)).isLessThan(targetCount(SECOND));
    assertMatchesFull(SECOND);
  }

  @Test
  @DisplayName("[GRD-02] 지난 실행 뒤 실적이 바뀌지 않은 회원은 증분 실행이 읽지 않는다")
  void unchangedMembersAreNotRead() {
    member("SPROUT");
    member("SPROUT");
    assertThat(readCount(run(FIRST))).isEqualTo(targetCount(FIRST));

    noonAfter(SECOND);

    assertThat(readCount(run(SECOND))).isZero();
  }

  @Test
  @DisplayName("[GRD-02] 배치를 며칠 건너뛰면 그 사이에 창에 들어오고 빠진 회원을 모두 다시 산정한다")
  void skippedDaysAreCovered() {
    LocalDate later = FIRST.plusDays(4);
    long entered = member("SPROUT");
    completed(entered, 3, FIRST.plusDays(2).atTime(9, 0));
    long left = member("SPROUT");
    completed(left, 3, YEAR_EDGE.plusDays(3));
    run(FIRST);
    assertThat(grade(entered)).isEqualTo("SPROUT");
    assertThat(grade(left)).isEqualTo("NORMAL");

    noonAfter(later);
    long execution = run(later);

    assertThat(readCount(execution)).isEqualTo(2);
    assertThat(grade(entered)).isEqualTo("NORMAL");
    assertThat(grade(left)).isEqualTo("SPROUT");
  }

  @Test
  @DisplayName("[GRD-02] 무작위 실적을 넣고 엿새를 이어 돌려도 날마다 증분 결과가 전체 재계산과 같다")
  void randomEventsMatchFullEveryDay() {
    Random random = new Random(606);
    member("SPROUT");
    List<Long> members = new ArrayList<>();
    for (int i = 0; i < 30; i++) {
      long member = member("SPROUT");
      members.add(member);
      completed(member, random.nextInt(5), OLD);
      for (int day = 0; day < 6; day++) {
        randomEvent(random, member, YEAR_EDGE.plusDays(day).plusHours(random.nextInt(24)));
        randomEvent(
            random,
            member,
            PENALTY_EDGE.plusDays(day).atStartOfDay().plusHours(random.nextInt(24)));
        randomEvent(random, member, FIRST.plusDays(day).atTime(random.nextInt(24), 0));
      }
    }
    run(FIRST);
    assertMatchesFull(FIRST);
    int changes = history();
    for (int day = 1; day < 6; day++) {
      LocalDate target = FIRST.plusDays(day);
      noonAfter(target);
      long execution = run(target);
      assertThat(readCount(execution)).isLessThan(targetCount(target));
      assertMatchesFull(target);
    }
    assertThat(history()).isGreaterThan(changes + members.size() / 3);
  }

  @Test
  @DisplayName("[GRD-02] 지난 GRADE가 실패했으면 다음 날 실행은 대상 전체를 다시 산정한다")
  void failedRunIsFollowedByFull() {
    long member = member("BEST");
    doThrow(new DataAccessResourceFailureException("등급 산정 DB 오류"))
        .when(spiedGradeService())
        .recalculateAll(any(), any(), any());
    assertThat(execute(FIRST).getStatus()).isEqualTo(BatchStatus.FAILED);
    Mockito.reset(spiedGradeService());

    noonAfter(SECOND);

    assertThat(readCount(run(SECOND))).isEqualTo(targetCount(SECOND));
    assertThat(grade(member)).isEqualTo("SPROUT");
  }

  @Test
  @DisplayName("[GRD-02] 지난 GRADE가 회원을 건너뛰었으면 다음 날 실행은 대상 전체를 다시 산정한다")
  void skippedMemberIsFollowedByFull() {
    long member = member("BEST");
    doThrow(new CannotAcquireLockException("잠금 대기 초과"))
        .when(spiedGradeService())
        .recalculateAll(argThat(ids -> ids != null && ids.contains(member)), any(), any());
    run(FIRST);
    assertThat(grade(member)).isEqualTo("BEST");
    Mockito.reset(spiedGradeService());

    noonAfter(SECOND);

    assertThat(readCount(run(SECOND))).isEqualTo(targetCount(SECOND));
    assertThat(grade(member)).isEqualTo("SPROUT");
  }

  @Test
  @DisplayName("[GRD-02] 지난 실행과 같은 기준일이면 전체를 산정한다")
  void sameTargetDateIsFull() {
    long member = member("SPROUT");
    completed(member, 3, SECOND.atTime(9, 0));
    noonAfter(SECOND);
    run(SECOND);
    assertThat(grade(member)).isEqualTo("NORMAL");

    assertThat(readCount(run(SECOND))).isEqualTo(targetCount(SECOND));
    assertThat(grade(member)).isEqualTo("NORMAL");
  }

  @Test
  @DisplayName(
      "[GRD-02] 더 늦은 기준일로 산정한 뒤 앞선 기준일들을 채우면 등급 산정을 건너뛰어 등급과 등급 변경 알림이 그대로이고, 다음 날 실행은 가장 늦은 기준일부터 이어 센다")
  void earlierTargetDateSkipsGrade() {
    LocalDate later = SECOND.plusDays(1);
    long member = member("SPROUT");
    completed(member, 3, SECOND.atTime(9, 0));
    noonAfter(later);
    run(later);
    assertThat(grade(member)).isEqualTo("NORMAL");
    int notifications = gradeNotifications(member);
    int histories = history();
    noonAfter(later.plusDays(1));
    completed(member, 1, later.plusDays(1).atTime(9, 0));

    assertThat(readCount(run(FIRST))).isZero();
    assertThat(readCount(run(SECOND))).isZero();

    assertThat(grade(member)).isEqualTo("NORMAL");
    assertThat(gradeNotifications(member)).isEqualTo(notifications);
    assertThat(history()).isEqualTo(histories);
    assertThat(readCount(run(later.plusDays(1)))).isEqualTo(1);
  }

  @Test
  @DisplayName("[GRD-02] 더 늦은 기준일의 GRADE가 실패했어도 앞선 기준일은 등급 산정을 건너뛰고, 같은 기준일 다음 실행은 전체를 산정한다")
  void earlierTargetDateSkipsGradeAfterFailedLaterRun() {
    long member = member("SPROUT");
    completed(member, 3, SECOND.atTime(9, 0));
    noonAfter(SECOND);
    doThrow(new DataAccessResourceFailureException("등급 산정 DB 오류"))
        .when(spiedGradeService())
        .recalculateAll(any(), any(), any());
    assertThat(execute(SECOND).getStatus()).isEqualTo(BatchStatus.FAILED);
    Mockito.reset(spiedGradeService());

    assertThat(readCount(run(FIRST))).isZero();
    assertThat(grade(member)).isEqualTo("SPROUT");

    assertThat(readCount(run(SECOND))).isEqualTo(targetCount(SECOND));
    assertThat(grade(member)).isEqualTo("NORMAL");
  }

  @Test
  @DisplayName("[GRD-02] 지난 실행 뒤 등급 정책이 바뀌었으면 대상 전체를 다시 산정한다")
  void policyChangeIsFull() {
    run(FIRST);
    jdbc.update(
        "UPDATE grade_policy SET updated_at = ? WHERE grade_code = 'GOOD'", BEFORE_FIRST_RUN);

    noonAfter(SECOND);

    assertThat(readCount(run(SECOND))).isEqualTo(targetCount(SECOND));
  }

  @Test
  @DisplayName("[GRD-02] 일요일이 지나는 실행은 전체를 산정하고, 증분 대상 밖에서 등급이 바뀐 회원만 WARN으로 남긴다")
  void sundayRecalculatesAllAndWarnsMissedMember(CapturedOutput output) {
    long missed = member("SPROUT");
    long known = member("SPROUT");
    run(FIRST);
    jdbc.update("UPDATE member SET grade_code = 'BEST' WHERE id = ?", missed);
    completed(known, 3, SECOND.atTime(9, 0));

    noonAfter(SUNDAY);
    long execution = run(SUNDAY);

    assertThat(readCount(execution)).isEqualTo(targetCount(SUNDAY));
    assertThat(grade(missed)).isEqualTo("SPROUT");
    assertThat(grade(known)).isEqualTo("NORMAL");
    assertThat(output.getOut()).contains("등급 증분 대상에서 빠졌던 회원이 있습니다. memberIds=[" + missed + "]");
  }

  private void randomEvent(Random random, long member, LocalDateTime at) {
    switch (random.nextInt(7)) {
      case 0 -> completed(member, 1 + random.nextInt(2), at);
      case 1 -> completedPost(member, at);
      case 2 -> review(member, 1 + random.nextInt(5), at);
      case 3 -> noShowIfFree(member, at.toLocalDate(), at);
      case 4 -> lateCancel(member, at.toLocalDate().plusDays(random.nextInt(3)), at);
      case 5 -> lostDispute(other, member, "ACCEPTED", at);
      default -> lostDispute(member, other, "DISMISSED", at);
    }
  }

  private void assertMatchesFull(LocalDate targetDate) {
    List<Long> all = gradeService.findRecalculateTargets(targetDate, 0, 100_000);
    List<GradeChangeResult> results =
        new TransactionTemplate(transactionManager)
            .execute(status -> {
              status.setRollbackOnly();
              return gradeService.recalculateAll(
                  all, targetDate, gradeService.findPoliciesHighestFirst());
            });
    assertThat(results)
        .hasSize(all.size())
        .noneMatch(result -> result.outcome() == GradeChangeResult.Outcome.CHANGED);
  }

  private void noonAfter(LocalDate targetDate) {
    doReturn(targetDate.plusDays(1).atTime(12, 0).atZone(ZONE).toInstant()).when(clock).instant();
  }

  private JobExecution execute(LocalDate targetDate) {
    BatchExecutionItem item = launcher.run(targetDate);
    BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);
    return jobRepository.getJobExecution(item.id());
  }

  private long run(LocalDate targetDate) {
    JobExecution execution = execute(targetDate);
    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    return execution.getId();
  }

  private long readCount(long executionId) {
    return jdbc.queryForObject(
        "SELECT READ_COUNT FROM BATCH_STEP_EXECUTION"
            + " WHERE JOB_EXECUTION_ID = ? AND STEP_NAME = 'GRADE'",
        Long.class,
        executionId);
  }

  private long targetCount(LocalDate targetDate) {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM member WHERE member_type = 'USER'"
            + " AND status IN ('ACTIVE', 'SUSPENDED')"
            + " AND (grade_locked_until IS NULL OR grade_locked_until < ?)",
        Long.class,
        targetDate);
  }

  private int gradeNotifications(long member) {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM notification WHERE member_id = ? AND type IN ('GRADE_UP', 'GRADE_DOWN')",
        Integer.class,
        member);
  }

  private int history() {
    return jdbc.queryForObject("SELECT COUNT(*) FROM grade_history", Integer.class);
  }

  private String grade(long member) {
    return jdbc.queryForObject("SELECT grade_code FROM member WHERE id = ?", String.class, member);
  }

  private long counterpart() {
    return MemberFixture.insertCounterpart(jdbc, "grb-c" + ++seq + "@farm.com");
  }

  private long member(String gradeCode) {
    String email = "grb-i" + ++seq + "@farm.com";
    jdbc.update(
        "INSERT INTO member (email, password, name, member_type, status, grade_code, created_at,"
            + " updated_at) VALUES (?, 'unused', '김농부', 'USER', 'ACTIVE', ?, ?, ?)",
        email,
        gradeCode,
        OLD,
        OLD);
    return jdbc.queryForObject("SELECT id FROM member WHERE email = ?", Long.class, email);
  }

  private void completed(long member, int count, LocalDateTime finishedAt) {
    for (int i = 0; i < count; i++) {
      long job = JobFixture.insert(jdbc, counterpart(), "CLOSED", OLD, List.of(FAR_WORK_DATE));
      ApplicationFixture.insertFinished(jdbc, job, member, "COMPLETED", finishedAt);
    }
  }

  private void completedPost(long poster, LocalDateTime completedAt) {
    long job =
        JobFixture.insert(
            jdbc, poster, "COMPLETED", OLD, List.of(completedAt.toLocalDate().minusDays(4)));
    jdbc.update("UPDATE job_post SET completed_at = ? WHERE id = ?", completedAt, job);
    ApplicationFixture.insertFinished(jdbc, job, counterpart(), "COMPLETED", completedAt);
  }

  private void review(long member, int rating, LocalDateTime createdAt) {
    long application = ApplicationFixture.insert(jdbc, sharedJob, other, "REJECTED");
    ReviewFixture.insert(jdbc, application, other, member, rating, createdAt);
  }

  private void noShow(long member, LocalDate workDate, LocalDateTime checkedAt) {
    long application = ApplicationFixture.insert(jdbc, sharedJob, member, "NO_SHOW");
    WorkScheduleFixture.noShow(jdbc, application, member, workDate);
    jdbc.update(
        "UPDATE work_schedule SET checked_at = ? WHERE application_id = ?", checkedAt, application);
  }

  private void noShowIfFree(long member, LocalDate workDate, LocalDateTime checkedAt) {
    Integer used =
        jdbc.queryForObject(
            "SELECT COUNT(*) FROM work_schedule WHERE worker_id = ? AND work_date = ?",
            Integer.class,
            member,
            workDate);
    if (used == 0) {
      noShow(member, workDate, checkedAt);
    }
  }

  private void noShows(long member, int count) {
    for (int i = 1; i <= count; i++) {
      LocalDate workDate = FIRST.minusDays(20L + i);
      noShow(member, workDate, workDate.atTime(18, 0));
    }
  }

  private void fileDispute(long worker, LocalDateTime createdAt) {
    Long schedule =
        jdbc.queryForObject(
            "SELECT MIN(id) FROM work_schedule WHERE worker_id = ?", Long.class, worker);
    jdbc.update("UPDATE work_schedule SET attendance = 'DISPUTED' WHERE id = ?", schedule);
    insertDispute(schedule, worker, other, "RECEIVED", createdAt, null);
  }

  private void lostDispute(long worker, long poster, String status, LocalDateTime processedAt) {
    long application = ApplicationFixture.insert(jdbc, sharedJob, worker, "COMPLETED");
    LocalDate workDate = LocalDate.of(2029, 1, 1).plusDays(++seq);
    WorkScheduleFixture.attended(jdbc, application, worker, workDate, "ADMIN");
    insertDispute(
        WorkScheduleFixture.idOf(jdbc, application, workDate),
        worker,
        poster,
        status,
        OLD,
        processedAt);
  }

  private void insertDispute(
      long schedule,
      long worker,
      long poster,
      String status,
      LocalDateTime createdAt,
      LocalDateTime processedAt) {
    jdbc.update(
        "INSERT INTO attendance_dispute (schedule_id, application_id, worker_id, poster_id,"
            + " reason, no_show_at, status, created_at, processed_at)"
            + " SELECT id, application_id, ?, ?, '출근했습니다.', ?, ?, ?, ?"
            + " FROM work_schedule WHERE id = ?",
        worker,
        poster,
        OLD,
        status,
        createdAt,
        processedAt,
        schedule);
  }

  private void lateCancel(long poster, LocalDate firstWorkDate, LocalDateTime canceledAt) {
    long job = JobFixture.insert(jdbc, poster, "CANCELED", OLD, List.of(firstWorkDate));
    long application = ApplicationFixture.insert(jdbc, job, other, "CANCELED");
    jdbc.update(
        "UPDATE job_application SET canceled_by = 'POSTER', canceled_at = ?, accepted_at = ?"
            + " WHERE id = ?",
        canceledAt,
        OLD,
        application);
  }

  private GradeService spiedGradeService() {
    return AopTestUtils.getUltimateTargetObject(gradeService);
  }
}
