package com.farmlink.grade;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.spy;

import com.farmlink.grade.domain.GradePolicy;
import com.farmlink.grade.dto.GradeAssignRequest;
import com.farmlink.grade.dto.GradeChangeResult;
import com.farmlink.grade.mapper.GradeMapper;
import com.farmlink.grade.service.GradeService;
import com.farmlink.member.service.MemberAdminService;
import com.farmlink.member.service.MemberService;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.ReviewFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import com.farmlink.support.WorkScheduleFixture;
import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.AopTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class GradeRecalculateInterleavingTest extends SpyBeansIntegrationTestBase {

  private static final String REASON = "우수 활동 회원으로 지정합니다.";

  @Autowired JdbcTemplate jdbc;
  @Autowired GradeMapper gradeMapper;
  @Autowired MemberService memberService;
  @Autowired MemberAdminService memberAdminService;
  @Autowired PlatformTransactionManager transactionManager;

  private long userId;
  private long posterId;
  private long adminId;
  private long jobId;
  private LocalDate targetDate;
  private int deals;

  @BeforeEach
  void setUp() {
    userId = MemberFixture.insert(jdbc, passwordEncoder, "gri-user@farm.com", "USER", "ACTIVE");
    posterId = MemberFixture.insert(jdbc, passwordEncoder, "gri-poster@farm.com", "USER", "ACTIVE");
    adminId = MemberFixture.insert(jdbc, passwordEncoder, "gri-admin@farm.com", "ADMIN", "ACTIVE");
    targetDate = LocalDate.now(clock).minusDays(1);
    LocalDate workDate = targetDate.minusDays(5);
    jobId =
        JobFixture.insert(jdbc, posterId, "COMPLETED", workDate.atStartOfDay(), List.of(workDate));
    jdbc.update(
        "UPDATE job_post SET completed_at = ? WHERE id = ?", targetDate.atTime(10, 0), jobId);
  }

  @AfterEach
  void cleanUp() {
    jdbc.update(
        "DELETE FROM notification WHERE member_id IN"
            + " (SELECT id FROM member WHERE email LIKE 'gri-%@farm.com')");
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
            + " (SELECT id FROM member WHERE email LIKE 'gri-%@farm.com')");
    jdbc.update(
        "DELETE FROM member_history WHERE member_id IN"
            + " (SELECT id FROM member WHERE email LIKE 'gri-%@farm.com')");
    jdbc.update("DELETE FROM member WHERE email LIKE 'gri-%@farm.com'");
  }

  @Test
  @DisplayName(
      "[GRD-03] 실적 집계가 끝나고 lockForUpdate를 부르기 직전에 관리자 등급 지정(내일 만료)이 커밋되면 recalculateAll은 SKIPPED이고 최종 등급은 지정 값이며 AUTO 이력은 없다 (ADR-094)")
  void manualAssignCommittedBeforeLockSkipsRecalculation() {
    completed(3);
    LocalDate tomorrow = LocalDate.now(clock).plusDays(1);
    GradeService service =
        serviceWithLockHook(() ->
            runInOtherThread(() ->
                gradeService.assign(
                    userId, new GradeAssignRequest("GOOD", REASON, tomorrow), adminId)));

    GradeChangeResult result = recalculate(service);

    assertThat(result.outcome()).isEqualTo(GradeChangeResult.Outcome.SKIPPED);
    assertThat(gradeCode()).isEqualTo("GOOD");
    assertThat(lockedUntil()).isEqualTo(tomorrow);
    assertThat(autoHistoryCount()).isZero();
  }

  @Test
  @DisplayName(
      "[GRD-02] 실적 집계가 끝나고 lockForUpdate를 부르기 직전에 회원이 WITHDRAWN으로 커밋되면 recalculateAll은 SKIPPED이고 등급과 이력이 그대로다 (ADR-094)")
  void withdrawCommittedBeforeLockSkipsRecalculation() {
    completed(3);
    GradeService service =
        serviceWithLockHook(() ->
            runInOtherThread(
                () -> jdbc.update("UPDATE member SET status = 'WITHDRAWN' WHERE id = ?", userId)));

    GradeChangeResult result = recalculate(service);

    assertThat(result.outcome()).isEqualTo(GradeChangeResult.Outcome.SKIPPED);
    assertThat(gradeCode()).isEqualTo("SPROUT");
    assertThat(autoHistoryCount()).isZero();
  }

  @Test
  @DisplayName("[GRD-02] 같은 청크의 한 회원이 잠근 뒤 대상이 아니게 되면 그 회원만 SKIPPED이고 나머지 회원은 등급이 바뀌어 이력과 알림이 생긴다")
  void notTargetAfterLockIsSkippedWhileOthersInSameChunkChange() {
    long secondId =
        MemberFixture.insert(jdbc, passwordEncoder, "gri-second@farm.com", "USER", "ACTIVE");
    completed(3);
    completed(secondId, 3);
    GradeService service =
        serviceWithLockHook(() ->
            runInOtherThread(
                () -> jdbc.update("UPDATE member SET status = 'WITHDRAWN' WHERE id = ?", userId)));

    List<GradeChangeResult> results = recalculate(service, List.of(userId, secondId));

    assertThat(results)
        .extracting(GradeChangeResult::memberId, GradeChangeResult::outcome)
        .containsExactly(
            tuple(userId, GradeChangeResult.Outcome.SKIPPED),
            tuple(secondId, GradeChangeResult.Outcome.CHANGED));
    assertThat(gradeCode(userId)).isEqualTo("SPROUT");
    assertThat(autoHistoryCount(userId)).isZero();
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM notification WHERE member_id = ?", Integer.class, userId))
        .isZero();
    assertThat(gradeCode(secondId)).isEqualTo("NORMAL");
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM grade_history WHERE member_id = ? AND change_type = 'AUTO'",
                Integer.class,
                secondId))
        .isEqualTo(1);
    assertThat(
            jdbc.queryForList(
                "SELECT type FROM notification WHERE member_id = ?", String.class, secondId))
        .containsExactly("GRADE_UP");
  }

  @Test
  @DisplayName(
      "[GRD-02] 실적 집계가 끝나고 lockForUpdate를 부르기 직전에 그 회원의 노쇼가 커밋되면 첫 recalculateAll은 노쇼 전 실적의 등급이고 다음 실행은 노쇼를 센 등급이다 (ADR-094)")
  void noShowCommittedBeforeLockIsCountedByNextRecalculation() {
    completed(30);
    review(5);
    AtomicBoolean fired = new AtomicBoolean(false);
    GradeService service =
        serviceWithLockHook(() -> {
          if (fired.compareAndSet(false, true)) {
            runInOtherThread(this::insertNoShow);
          }
        });

    GradeChangeResult first = recalculate(service);

    assertThat(first.outcome()).isEqualTo(GradeChangeResult.Outcome.CHANGED);
    assertThat(first.afterGrade()).isEqualTo("BEST");
    assertThat(gradeCode()).isEqualTo("BEST");

    GradeChangeResult second = recalculate(service);

    assertThat(second.outcome()).isEqualTo(GradeChangeResult.Outcome.CHANGED);
    assertThat(second.afterGrade()).isEqualTo("GOOD");
    assertThat(gradeCode()).isEqualTo("GOOD");
    assertThat(autoHistoryCount()).isEqualTo(2);
  }

  private GradeService serviceWithLockHook(Runnable beforeLock) {
    MemberService target = AopTestUtils.getUltimateTargetObject(memberService);
    MemberService spied = spy(target);
    doAnswer(
            invocation -> {
              beforeLock.run();
              return target.lockForUpdate(invocation.getArgument(0));
            })
        .when(spied)
        .lockForUpdate(anyCollection());
    return new GradeService(gradeMapper, spied, memberAdminService, notificationService, clock);
  }

  private GradeChangeResult recalculate(GradeService service) {
    return recalculate(service, List.of(userId)).getFirst();
  }

  private List<GradeChangeResult> recalculate(GradeService service, List<Long> ids) {
    List<GradePolicy> policies = gradeMapper.findPoliciesHighestFirst();
    return new TransactionTemplate(transactionManager)
        .execute(status -> service.recalculateAll(ids, targetDate, policies));
  }

  private void completed(int count) {
    completed(userId, count);
  }

  private void completed(long memberId, int count) {
    for (int i = 0; i < count; i++) {
      long poster = MemberFixture.insertCounterpart(jdbc, "gri-deal" + (++deals) + "@farm.com");
      long job =
          JobFixture.insert(
              jdbc, poster, "CLOSED", targetDate.atStartOfDay(), List.of(targetDate.minusDays(5)));
      ApplicationFixture.insertFinished(jdbc, job, memberId, "COMPLETED", targetDate.atTime(10, 0));
    }
  }

  private void review(int rating) {
    long application = ApplicationFixture.insert(jdbc, jobId, posterId, "REJECTED");
    ReviewFixture.insert(jdbc, application, posterId, userId, rating, targetDate.atTime(10, 0));
  }

  private void insertNoShow() {
    long application = ApplicationFixture.insert(jdbc, jobId, userId, "NO_SHOW");
    WorkScheduleFixture.noShow(jdbc, application, userId, targetDate.minusDays(1));
  }

  private void runInOtherThread(Runnable action) {
    try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
      Future<?> future = executor.submit(action);
      future.get();
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private String gradeCode() {
    return gradeCode(userId);
  }

  private String gradeCode(long memberId) {
    return jdbc.queryForObject(
        "SELECT grade_code FROM member WHERE id = ?", String.class, memberId);
  }

  private LocalDate lockedUntil() {
    Date value =
        jdbc.queryForObject(
            "SELECT grade_locked_until FROM member WHERE id = ?", Date.class, userId);
    return value == null ? null : value.toLocalDate();
  }

  private int autoHistoryCount() {
    return autoHistoryCount(userId);
  }

  private int autoHistoryCount(long memberId) {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM grade_history WHERE member_id = ? AND change_type = 'AUTO'",
        Integer.class,
        memberId);
  }
}
