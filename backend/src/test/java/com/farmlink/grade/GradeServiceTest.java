package com.farmlink.grade;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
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
import com.farmlink.grade.domain.NewGradeHistory;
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
import com.farmlink.notification.domain.NotificationDraft;
import com.farmlink.notification.domain.NotificationType;
import com.farmlink.notification.service.NotificationService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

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
  private final NotificationService notificationService = mock(NotificationService.class);
  private final GradeService service =
      new GradeService(mapper, memberService, memberAdminService, notificationService, FIXED);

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
      "[GRD-02] recalculateAll은 등급이 바뀌면 changeGrades로 쓰고 AUTO 이력의 created_at에 Clock 시각을 기록한다")
  void recalculateRecordsAutoHistoryAtClockTime() {
    LocalDate targetDate = LocalDate.of(2031, 3, 31);
    when(memberService.findGrades(List.of(MEMBER_ID)))
        .thenReturn(List.of(new MemberGrade(MEMBER_ID, "SPROUT")));
    when(memberService.lockForUpdate(List.of(MEMBER_ID)))
        .thenReturn(List.of(gradeLock(MemberType.USER, MemberStatus.SUSPENDED, "SPROUT", null)));
    when(mapper.findStatsByIds(List.of(MEMBER_ID), targetDate, targetDate.minusDays(364), 7))
        .thenReturn(List.of(new GradeMemberStats(MEMBER_ID, 9, 3, 3, 0)));

    GradeChangeResult result =
        service.recalculateAll(List.of(MEMBER_ID), targetDate, POLICIES).getFirst();

    assertThat(result.outcome()).isEqualTo(GradeChangeResult.Outcome.CHANGED);
    verify(memberService).changeGrades(List.of(MEMBER_ID), "NORMAL");
    verify(mapper)
        .insertAutoHistories(List.of(new NewGradeHistory(MEMBER_ID, "SPROUT", "NORMAL")), NOW_KST);
    verify(notificationService)
        .notifyEach(
            NotificationType.GRADE_UP,
            List.of(
                new NotificationDraft(MEMBER_ID, null, null, null, Map.of("grade", "일반"), null)));
  }

  @Test
  @DisplayName(
      "[GRD-02] recalculateAll은 잠근 뒤 ADMIN·WITHDRAWN으로 읽힌 회원과 grade_locked_until >= targetDate로 읽힌 회원의 등급을 바꾸지 않고 SKIPPED를 돌려준다")
  void recalculateSkipsWhenNotTargetAfterLock() {
    LocalDate targetDate = LocalDate.of(2031, 3, 31);
    when(mapper.findStatsByIds(List.of(MEMBER_ID), targetDate, targetDate.minusDays(364), 7))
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
    verify(memberService, never()).changeGrades(anyCollection(), any(String.class));
    verify(mapper, never()).insertHistory(any(), any(), any(), any(), any(), any(), any(), any());
    verify(mapper, never()).insertAutoHistories(any(), any());
    verify(notificationService, never()).notifyEach(any(), any());
  }

  @Test
  @DisplayName("[GRD-02] recalculateAll은 한 청크에서 계산한 등급이 현재와 다른 회원만 id 오름차순으로 lockForUpdate로 잠근다")
  void recalculateAllLocksOnlyMembersWhoseGradeChanges() {
    long lowId = 10L;
    long unchangedId = 20L;
    long highId = 30L;
    List<Long> memberIds = List.of(highId, unchangedId, lowId);
    LocalDate targetDate = LocalDate.of(2031, 3, 31);
    when(mapper.findStatsByIds(memberIds, targetDate, targetDate.minusDays(364), 7))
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
    when(mapper.findStatsByIds(List.of(MEMBER_ID), targetDate, targetDate.minusDays(364), 7))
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
    verify(memberService, never()).changeGrades(anyCollection(), any(String.class));
    verify(mapper, never()).insertAutoHistories(any(), any());
    verify(notificationService, never()).notifyEach(any(), any());
  }

  @Test
  @DisplayName(
      "[GRD-02] recalculateAll은 새 등급마다 changeGrades를 한 번, insertAutoHistories를 한 번, 종류마다 notifyEach를 한 번 부른다")
  void recalculateAllBatchesWritesByNewGradeAndNotificationType() {
    long up1 = 10L;
    long down = 20L;
    long up2 = 30L;
    long unchanged = 40L;
    List<Long> memberIds = List.of(unchanged, up2, down, up1);
    LocalDate targetDate = LocalDate.of(2031, 3, 31);
    when(mapper.findStatsByIds(memberIds, targetDate, targetDate.minusDays(364), 7))
        .thenReturn(
            List.of(
                new GradeMemberStats(up1, 9, 3, 3, 0),
                new GradeMemberStats(down, 0, 0, 30, 1),
                new GradeMemberStats(up2, 0, 0, 3, 0),
                new GradeMemberStats(unchanged, 0, 0, 0, 0)));
    when(memberService.findGrades(memberIds))
        .thenReturn(
            List.of(
                new MemberGrade(up1, "SPROUT"),
                new MemberGrade(down, "BEST"),
                new MemberGrade(up2, "SPROUT"),
                new MemberGrade(unchanged, "SPROUT")));
    when(memberService.lockForUpdate(List.of(up1, down, up2)))
        .thenReturn(
            List.of(
                new MemberGradeLock(up1, MemberType.USER, MemberStatus.ACTIVE, "SPROUT", null),
                new MemberGradeLock(down, MemberType.USER, MemberStatus.ACTIVE, "BEST", null),
                new MemberGradeLock(up2, MemberType.USER, MemberStatus.ACTIVE, "SPROUT", null)));

    List<GradeChangeResult> results = service.recalculateAll(memberIds, targetDate, POLICIES);

    verify(memberService).changeGrades(List.of(up1, up2), "NORMAL");
    verify(memberService).changeGrades(List.of(down), "GOOD");
    ArgumentCaptor<List<NewGradeHistory>> histories = ArgumentCaptor.forClass(List.class);
    verify(mapper).insertAutoHistories(histories.capture(), eq(NOW_KST));
    assertThat(histories.getValue())
        .containsExactly(
            new NewGradeHistory(up1, "SPROUT", "NORMAL"),
            new NewGradeHistory(down, "BEST", "GOOD"),
            new NewGradeHistory(up2, "SPROUT", "NORMAL"));
    ArgumentCaptor<List<NotificationDraft>> upDrafts = ArgumentCaptor.forClass(List.class);
    verify(notificationService).notifyEach(eq(NotificationType.GRADE_UP), upDrafts.capture());
    assertThat(upDrafts.getValue())
        .containsExactly(
            new NotificationDraft(up1, null, null, null, Map.of("grade", "일반"), null),
            new NotificationDraft(up2, null, null, null, Map.of("grade", "일반"), null));
    ArgumentCaptor<List<NotificationDraft>> downDrafts = ArgumentCaptor.forClass(List.class);
    verify(notificationService).notifyEach(eq(NotificationType.GRADE_DOWN), downDrafts.capture());
    assertThat(downDrafts.getValue())
        .containsExactly(
            new NotificationDraft(down, null, null, null, Map.of("grade", "우수"), null));
    assertThat(results)
        .extracting(
            GradeChangeResult::memberId,
            GradeChangeResult::outcome,
            GradeChangeResult::beforeGrade,
            GradeChangeResult::afterGrade)
        .containsExactly(
            tuple(up1, GradeChangeResult.Outcome.CHANGED, "SPROUT", "NORMAL"),
            tuple(down, GradeChangeResult.Outcome.CHANGED, "BEST", "GOOD"),
            tuple(up2, GradeChangeResult.Outcome.CHANGED, "SPROUT", "NORMAL"),
            tuple(unchanged, GradeChangeResult.Outcome.UNCHANGED, "SPROUT", "SPROUT"));
  }

  @Test
  @DisplayName("[GRD-09] getProgress는 Clock의 오늘을 기준일로 1년 실적을 조회한다")
  void progressUsesClockToday() {
    LocalDate today = LocalDate.of(2031, 4, 1);
    when(memberService.getMe(MEMBER_ID)).thenReturn(memberWith("SPROUT", null));
    when(mapper.findStatsByIds(List.of(MEMBER_ID), today, today.minusDays(364), 7))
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
        null,
        false,
        false);
  }
}
