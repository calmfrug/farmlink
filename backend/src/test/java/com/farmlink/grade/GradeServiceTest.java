package com.farmlink.grade;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.grade.domain.GradeChangeType;
import com.farmlink.grade.domain.GradeMemberStats;
import com.farmlink.grade.domain.GradePolicy;
import com.farmlink.grade.dto.GradeAssignRequest;
import com.farmlink.grade.dto.GradeChangeResult;
import com.farmlink.grade.mapper.GradeMapper;
import com.farmlink.grade.service.GradeService;
import com.farmlink.member.domain.MemberGrade;
import com.farmlink.member.domain.MemberGradeLock;
import com.farmlink.member.domain.MemberLock;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.domain.MemberType;
import com.farmlink.member.dto.MemberMe;
import com.farmlink.member.service.MemberAdminService;
import com.farmlink.member.service.MemberService;
import com.farmlink.notification.service.NotificationService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class GradeServiceTest {

  private static final Clock FIXED =
      Clock.fixed(Instant.parse("2031-04-01T03:00:00Z"), ZoneId.of("Asia/Seoul"));
  private static final LocalDate TOMORROW = LocalDate.of(2031, 4, 2);
  private static final LocalDateTime NOW_KST = LocalDateTime.of(2031, 4, 1, 12, 0, 0);
  private static final long MEMBER_ID = 10L;
  private static final long ADMIN_ID = 1L;
  private static final String REASON = "우수 활동 회원으로 지정합니다.";
  private static final List<GradePolicy> POLICIES =
      List.of(
          new GradePolicy("BEST", "최우수", 4, 30, new BigDecimal("4.5"), 0),
          new GradePolicy("GOOD", "우수", 3, 10, new BigDecimal("4.0"), 1),
          new GradePolicy("NORMAL", "일반", 2, 3, new BigDecimal("3.0"), 2),
          new GradePolicy("SPROUT", "새싹", 1, 0, null, null));

  private final GradeMapper mapper = mock(GradeMapper.class);
  private final MemberService memberService = mock(MemberService.class);
  private final MemberAdminService memberAdminService = mock(MemberAdminService.class);
  private final GradeService service =
      new GradeService(
          mapper, memberService, memberAdminService, mock(NotificationService.class), FIXED);

  @Test
  @DisplayName("[GRD-03] ADMIN·WITHDRAWN 대상 지정은 changeGrade를 부르지 않고 INVALID_STATE를 던진다")
  void adminOrWithdrawnIsInvalidState() {
    when(mapper.existsPolicy("GOOD")).thenReturn(true);
    List<MemberLock> targets =
        List.of(
            new MemberLock(MEMBER_ID, MemberType.ADMIN, MemberStatus.ACTIVE),
            new MemberLock(MEMBER_ID, MemberType.USER, MemberStatus.WITHDRAWN));

    for (MemberLock target : targets) {
      when(memberService.lockMixed(anyCollection(), anyCollection())).thenReturn(List.of(target));

      assertThatThrownBy(() ->
              service.assign(MEMBER_ID, new GradeAssignRequest("GOOD", REASON, TOMORROW), ADMIN_ID))
          .isInstanceOf(BusinessException.class)
          .extracting(e -> ((BusinessException) e).errorCode())
          .isEqualTo(ErrorCode.INVALID_STATE);
    }
    verify(memberService, never()).changeGrade(any(), any(), any());
    verify(mapper, never()).insertHistory(any(), any(), any(), any(), any(), any(), any(), any());
    verify(memberAdminService, never())
        .recordGradeAssigned(any(), any(), any(), any(), any(), any(), any());
  }

  @Test
  @DisplayName("[GRD-03] SUSPENDED USER 지정은 changeGrade를 부르고 MANUAL 이력의 created_at은 Clock 시각이다")
  void suspendedUserIsAssigned() {
    when(mapper.existsPolicy("GOOD")).thenReturn(true);
    when(memberService.lockMixed(List.of(MEMBER_ID), List.of(ADMIN_ID)))
        .thenReturn(
            List.of(
                new MemberLock(ADMIN_ID, MemberType.ADMIN, MemberStatus.ACTIVE),
                new MemberLock(MEMBER_ID, MemberType.USER, MemberStatus.SUSPENDED)));
    when(memberService.getMe(MEMBER_ID)).thenReturn(memberWith("SPROUT", null));

    service.assign(MEMBER_ID, new GradeAssignRequest("GOOD", REASON, TOMORROW), ADMIN_ID);

    verify(memberService).changeGrade(MEMBER_ID, "GOOD", TOMORROW);
    verify(mapper)
        .insertHistory(
            MEMBER_ID,
            "SPROUT",
            "GOOD",
            GradeChangeType.MANUAL,
            REASON,
            TOMORROW,
            ADMIN_ID,
            NOW_KST);
    verify(memberAdminService)
        .recordGradeAssigned(MEMBER_ID, "SPROUT", "GOOD", null, TOMORROW, REASON, ADMIN_ID);
  }

  @Test
  @DisplayName(
      "[GRD-02] recalculateAll은 등급이 바뀌면 changeGrade에 lockedUntil null을 넘기고 AUTO 이력의 created_at에 Clock 시각을 기록한다")
  void recalculateRecordsAutoHistoryAtClockTime() {
    LocalDate targetDate = LocalDate.of(2031, 3, 31);
    when(memberService.findGrades(List.of(MEMBER_ID)))
        .thenReturn(List.of(new MemberGrade(MEMBER_ID, "SPROUT")));
    when(memberService.lockForUpdate(List.of(MEMBER_ID)))
        .thenReturn(List.of(gradeLock(MemberType.USER, MemberStatus.SUSPENDED, "SPROUT", null)));
    when(mapper.findStatsByIds(List.of(MEMBER_ID), targetDate, targetDate.minusDays(364)))
        .thenReturn(List.of(new GradeMemberStats(MEMBER_ID, 9, 3, 3, 0)));

    GradeChangeResult result =
        service.recalculateAll(List.of(MEMBER_ID), targetDate, POLICIES).getFirst();

    assertThat(result.outcome()).isEqualTo(GradeChangeResult.Outcome.CHANGED);
    verify(memberService).changeGrade(MEMBER_ID, "NORMAL", null);
    verify(mapper)
        .insertHistory(
            MEMBER_ID, "SPROUT", "NORMAL", GradeChangeType.AUTO, null, null, null, NOW_KST);
  }

  @Test
  @DisplayName(
      "[GRD-02] recalculateAll은 잠근 뒤 ADMIN·WITHDRAWN으로 읽힌 회원과 grade_locked_until >= targetDate로 읽힌 회원의 등급을 바꾸지 않고 SKIPPED를 돌려준다")
  void recalculateSkipsWhenNotTargetAfterLock() {
    LocalDate targetDate = LocalDate.of(2031, 3, 31);
    when(mapper.findStatsByIds(List.of(MEMBER_ID), targetDate, targetDate.minusDays(364)))
        .thenReturn(List.of(new GradeMemberStats(MEMBER_ID, 9, 3, 3, 0)));
    when(memberService.findGrades(List.of(MEMBER_ID)))
        .thenReturn(List.of(new MemberGrade(MEMBER_ID, "SPROUT")));
    List<MemberGradeLock> notTargets =
        List.of(
            gradeLock(MemberType.ADMIN, MemberStatus.ACTIVE, "SPROUT", null),
            gradeLock(MemberType.USER, MemberStatus.WITHDRAWN, "SPROUT", null),
            gradeLock(MemberType.USER, MemberStatus.ACTIVE, "GOOD", targetDate));
    for (MemberGradeLock lock : notTargets) {
      when(memberService.lockForUpdate(List.of(MEMBER_ID))).thenReturn(List.of(lock));

      assertThat(
              service.recalculateAll(List.of(MEMBER_ID), targetDate, POLICIES).getFirst().outcome())
          .isEqualTo(GradeChangeResult.Outcome.SKIPPED);
    }
    verify(memberService, times(3)).lockForUpdate(List.of(MEMBER_ID));
    verify(memberService, never()).changeGrade(any(), any(), any());
    verify(mapper, never()).insertHistory(any(), any(), any(), any(), any(), any(), any(), any());
  }

  @Test
  @DisplayName("[GRD-02] recalculateAll은 한 청크에서 계산한 등급이 현재와 다른 회원만 id 오름차순으로 lockForUpdate로 잠근다")
  void recalculateAllLocksOnlyMembersWhoseGradeChanges() {
    long lowId = 10L;
    long unchangedId = 20L;
    long highId = 30L;
    List<Long> memberIds = List.of(highId, unchangedId, lowId);
    LocalDate targetDate = LocalDate.of(2031, 3, 31);
    when(mapper.findStatsByIds(memberIds, targetDate, targetDate.minusDays(364)))
        .thenReturn(
            List.of(
                new GradeMemberStats(highId, 9, 3, 3, 0),
                new GradeMemberStats(unchangedId, 0, 0, 0, 0),
                new GradeMemberStats(lowId, 9, 3, 3, 0)));
    when(memberService.findGrades(memberIds))
        .thenReturn(
            List.of(
                new MemberGrade(highId, "SPROUT"),
                new MemberGrade(unchangedId, "SPROUT"),
                new MemberGrade(lowId, "SPROUT")));
    when(memberService.lockForUpdate(List.of(lowId, highId)))
        .thenReturn(
            List.of(
                new MemberGradeLock(lowId, MemberType.USER, MemberStatus.ACTIVE, "SPROUT", null),
                new MemberGradeLock(highId, MemberType.USER, MemberStatus.ACTIVE, "SPROUT", null)));

    List<GradeChangeResult> results = service.recalculateAll(memberIds, targetDate, POLICIES);

    verify(memberService).lockForUpdate(List.of(lowId, highId));
    assertThat(results)
        .extracting(GradeChangeResult::memberId, GradeChangeResult::outcome)
        .containsExactly(
            tuple(lowId, GradeChangeResult.Outcome.CHANGED),
            tuple(unchangedId, GradeChangeResult.Outcome.UNCHANGED),
            tuple(highId, GradeChangeResult.Outcome.CHANGED));
  }

  @Test
  @DisplayName("[GRD-02] recalculateAll은 계산한 등급이 현재와 모두 같으면 lockForUpdate를 부르지 않는다")
  void recalculateAllDoesNotLockWhenAllGradesUnchanged() {
    LocalDate targetDate = LocalDate.of(2031, 3, 31);
    when(mapper.findStatsByIds(List.of(MEMBER_ID), targetDate, targetDate.minusDays(364)))
        .thenReturn(List.of(new GradeMemberStats(MEMBER_ID, 0, 0, 0, 0)));
    when(memberService.findGrades(List.of(MEMBER_ID)))
        .thenReturn(List.of(new MemberGrade(MEMBER_ID, "SPROUT")));

    List<GradeChangeResult> results =
        service.recalculateAll(List.of(MEMBER_ID), targetDate, POLICIES);

    assertThat(results)
        .singleElement()
        .extracting(GradeChangeResult::outcome)
        .isEqualTo(GradeChangeResult.Outcome.UNCHANGED);
    verify(memberService, never()).lockForUpdate(anyCollection());
  }

  @Test
  @DisplayName("[GRD-09] getProgress는 Clock의 오늘을 기준일로 1년 실적을 조회한다")
  void progressUsesClockToday() {
    LocalDate today = LocalDate.of(2031, 4, 1);
    when(memberService.getMe(MEMBER_ID)).thenReturn(memberWith("SPROUT", null));
    when(mapper.findStatsByIds(List.of(MEMBER_ID), today, today.minusDays(364)))
        .thenReturn(List.of(new GradeMemberStats(MEMBER_ID, 0, 0, 2, 0)));
    when(mapper.findPoliciesHighestFirst()).thenReturn(POLICIES);

    var progress = service.getProgress(MEMBER_ID);

    assertThat(progress.completedCount()).isEqualTo(2);
    assertThat(progress.next().gradeCode()).isEqualTo("NORMAL");
  }

  private static MemberGradeLock gradeLock(
      MemberType type, MemberStatus status, String gradeCode, LocalDate lockedUntil) {
    return new MemberGradeLock(MEMBER_ID, type, status, gradeCode, lockedUntil);
  }

  private static MemberMe memberWith(String gradeCode, LocalDate lockedUntil) {
    return new MemberMe(
        MEMBER_ID,
        "user@farm.com",
        "김농부",
        null,
        null,
        null,
        MemberType.USER,
        MemberStatus.SUSPENDED,
        gradeCode,
        null,
        lockedUntil,
        null);
  }
}
