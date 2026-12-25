package com.farmlink.grade.service;

import com.farmlink.common.config.ClockConfig;
import com.farmlink.common.dto.PageRequest;
import com.farmlink.common.dto.PageResponse;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.common.exception.FieldError;
import com.farmlink.common.validation.PeriodRules;
import com.farmlink.grade.domain.GradeChangePeriod;
import com.farmlink.grade.domain.GradeChangeType;
import com.farmlink.grade.domain.GradeHistoryRow;
import com.farmlink.grade.domain.GradeMemberStats;
import com.farmlink.grade.domain.GradePolicy;
import com.farmlink.grade.domain.GradeStats;
import com.farmlink.grade.domain.NewGradeHistory;
import com.farmlink.grade.dto.GradeAssignRequest;
import com.farmlink.grade.dto.GradeChangeResult;
import com.farmlink.grade.dto.GradeCriteria;
import com.farmlink.grade.dto.GradeHistoryItem;
import com.farmlink.grade.dto.GradeProgress;
import com.farmlink.grade.mapper.GradeMapper;
import com.farmlink.member.domain.MemberGrade;
import com.farmlink.member.domain.MemberGradeLock;
import com.farmlink.member.domain.MemberLock;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.domain.MemberType;
import com.farmlink.member.dto.MemberAdminDetail;
import com.farmlink.member.dto.MemberMe;
import com.farmlink.member.service.MemberAdminService;
import com.farmlink.member.service.MemberService;
import com.farmlink.notification.domain.NotificationDraft;
import com.farmlink.notification.domain.NotificationType;
import com.farmlink.notification.service.NotificationService;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GradeService {

  private static final int RECENT_DAYS = 365;
  private static final int SETTLED_MEMBER_DAYS = 7;
  private static final int PENALTY_DAYS = 90;
  private static final String LOCKED_UNTIL_MESSAGE = "만료일은 오늘 다음 날 이후로 고르세요.";
  private static final LocalDate DATE_MAX = PeriodRules.DATE_MAX;
  private static final String DATE_RANGE_MESSAGE = PeriodRules.DATE_RANGE_MESSAGE;
  private static final String UNSELECTABLE_MESSAGE = "선택할 수 없는 값입니다. 목록에서 다시 고르세요.";

  private final GradeMapper mapper;
  private final MemberService memberService;
  private final MemberAdminService memberAdminService;
  private final NotificationService notificationService;
  private final Clock clock;

  public GradeService(
      GradeMapper mapper,
      MemberService memberService,
      MemberAdminService memberAdminService,
      NotificationService notificationService,
      Clock clock) {
    this.mapper = mapper;
    this.memberService = memberService;
    this.memberAdminService = memberAdminService;
    this.notificationService = notificationService;
    this.clock = clock;
  }

  @Transactional
  public MemberAdminDetail assign(Long memberId, GradeAssignRequest request, Long adminId) {
    MemberLock target =
        memberService.lockMixed(List.of(memberId), List.of(adminId)).stream()
            .filter(lock -> lock.id().equals(memberId))
            .findFirst()
            .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    if (!request.lockedUntil().isAfter(LocalDate.now(clock))) {
      throw invalid("lockedUntil", LOCKED_UNTIL_MESSAGE);
    }
    if (request.lockedUntil().isAfter(DATE_MAX)) {
      throw invalid("lockedUntil", DATE_RANGE_MESSAGE);
    }
    if (!mapper.existsPolicy(request.gradeCode())) {
      throw invalid("gradeCode", UNSELECTABLE_MESSAGE);
    }
    if (target.memberType() == MemberType.ADMIN || target.status() == MemberStatus.WITHDRAWN) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    MemberMe before = memberService.getMe(memberId);
    memberService.changeGrade(memberId, request.gradeCode(), request.lockedUntil());
    mapper.insertHistory(
        memberId,
        before.gradeCode(),
        request.gradeCode(),
        GradeChangeType.MANUAL,
        request.reason(),
        request.lockedUntil(),
        adminId,
        LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS));
    memberAdminService.recordGradeAssigned(
        memberId,
        before.gradeCode(),
        request.gradeCode(),
        before.gradeLockedUntil(),
        request.lockedUntil(),
        request.reason(),
        adminId);
    return memberAdminService.getMasked(memberId);
  }

  @Transactional(readOnly = true)
  public List<Long> findRecalculateTargets(LocalDate targetDate, long afterId, int limit) {
    return mapper.findTargetIds(targetDate, afterId, limit);
  }

  @Transactional(readOnly = true)
  public List<Long> findChangedTargets(LocalDate lastTargetDate, LocalDate targetDate) {
    return mapper.findChangedTargetIds(
        GradeChangePeriod.between(lastTargetDate, targetDate, RECENT_DAYS, PENALTY_DAYS));
  }

  @Transactional(readOnly = true)
  public boolean isPolicyChangedAfter(LocalDate lastTargetDate) {
    return mapper.existsPolicyUpdatedSince(lastTargetDate.plusDays(1));
  }

  @Transactional(readOnly = true)
  public List<GradePolicy> findPoliciesHighestFirst() {
    return mapper.findPoliciesHighestFirst();
  }

  @Transactional
  public List<GradeChangeResult> recalculateAll(
      List<Long> memberIds, LocalDate targetDate, List<GradePolicy> policies) {
    if (memberIds.isEmpty()) {
      return List.of();
    }
    Map<Long, GradeStats> stats =
        mapper
            .findStatsByIds(
                memberIds, targetDate, targetDate.minusDays(RECENT_DAYS - 1), SETTLED_MEMBER_DAYS)
            .stream()
            .collect(Collectors.toMap(GradeMemberStats::memberId, GradeMemberStats::stats));
    Map<Long, GradeChangeResult> results = new TreeMap<>();
    memberIds.forEach(id -> results.put(id, GradeChangeResult.skipped(id)));
    Map<Long, GradePolicy> changes = new TreeMap<>();
    for (MemberGrade member : memberService.findGrades(memberIds)) {
      GradePolicy after = decide(stats.get(member.id()), policies);
      if (after.gradeCode().equals(member.gradeCode())) {
        results.put(member.id(), unchanged(member.id(), member.gradeCode()));
      } else {
        changes.put(member.id(), after);
      }
    }
    if (!changes.isEmpty()) {
      List<AppliedChange> applied = new ArrayList<>();
      for (MemberGradeLock lock : memberService.lockForUpdate(List.copyOf(changes.keySet()))) {
        if (!isGradeTarget(lock, targetDate)) {
          continue;
        }
        GradePolicy after = changes.get(lock.id());
        if (after.gradeCode().equals(lock.gradeCode())) {
          results.put(lock.id(), unchanged(lock.id(), lock.gradeCode()));
          continue;
        }
        GradePolicy before = findPolicy(policies, lock.gradeCode());
        applied.add(new AppliedChange(lock.id(), before, after));
        results.put(
            lock.id(),
            new GradeChangeResult(
                lock.id(), GradeChangeResult.Outcome.CHANGED, lock.gradeCode(), after.gradeCode()));
      }
      if (!applied.isEmpty()) {
        applyChanges(applied);
      }
    }
    return List.copyOf(results.values());
  }

  private static GradeChangeResult unchanged(Long memberId, String gradeCode) {
    return new GradeChangeResult(
        memberId, GradeChangeResult.Outcome.UNCHANGED, gradeCode, gradeCode);
  }

  private static GradePolicy decide(GradeStats stats, List<GradePolicy> policies) {
    return policies.stream()
        .filter(policy -> policy.accepts(stats))
        .findFirst()
        .orElseThrow(() -> new IllegalStateException("grade_policy에 맞는 등급이 없다"));
  }

  private void applyChanges(List<AppliedChange> applied) {
    Map<String, List<Long>> idsByGrade = new TreeMap<>();
    List<NewGradeHistory> histories = new ArrayList<>();
    Map<NotificationType, List<NotificationDraft>> draftsByType =
        new EnumMap<>(NotificationType.class);
    for (AppliedChange change : applied) {
      GradePolicy before = change.before();
      GradePolicy after = change.after();
      idsByGrade
          .computeIfAbsent(after.gradeCode(), key -> new ArrayList<>())
          .add(change.memberId());
      histories.add(new NewGradeHistory(change.memberId(), before.gradeCode(), after.gradeCode()));
      NotificationType type =
          after.sortOrder() > before.sortOrder()
              ? NotificationType.GRADE_UP
              : NotificationType.GRADE_DOWN;
      draftsByType
          .computeIfAbsent(type, key -> new ArrayList<>())
          .add(
              new NotificationDraft(
                  change.memberId(), null, null, null, Map.of("grade", after.gradeName()), null));
    }
    idsByGrade.forEach((gradeCode, ids) -> memberService.changeGrades(ids, gradeCode));
    mapper.insertAutoHistories(histories, LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS));
    draftsByType.forEach(notificationService::notifyEach);
  }

  private record AppliedChange(Long memberId, GradePolicy before, GradePolicy after) {}

  @Transactional(readOnly = true)
  public GradeProgress getProgress(Long memberId) {
    LocalDate today = LocalDate.now(clock);
    MemberMe member = memberService.getMe(memberId);
    GradeStats stats =
        mapper
            .findStatsByIds(
                List.of(memberId), today, today.minusDays(RECENT_DAYS - 1), SETTLED_MEMBER_DAYS)
            .getFirst()
            .stats();
    List<GradePolicy> policies = mapper.findPoliciesHighestFirst();
    GradePolicy current = findPolicy(policies, member.gradeCode());
    GradePolicy next =
        policies.stream()
            .filter(policy -> policy.sortOrder() == current.sortOrder() + 1)
            .findFirst()
            .orElse(null);
    BigDecimal avgRating =
        stats.reviewCount() == 0
            ? null
            : BigDecimal.valueOf(stats.ratingSum())
                .divide(BigDecimal.valueOf(stats.reviewCount()), 1, RoundingMode.HALF_UP);
    return new GradeProgress(
        current.gradeCode(),
        current.gradeName(),
        member.gradeLockedUntil(),
        stats.completedCount(),
        avgRating,
        stats.penalty(),
        GradeCriteria.of(current),
        next == null ? null : GradeCriteria.of(next),
        next == null
            ? null
            : new GradeProgress.NextMet(
                next.completedPasses(stats), next.ratingPasses(stats), next.penaltyPasses(stats)));
  }

  private static GradePolicy findPolicy(List<GradePolicy> policies, String gradeCode) {
    return policies.stream()
        .filter(policy -> policy.gradeCode().equals(gradeCode))
        .findFirst()
        .orElseThrow(() -> new IllegalStateException("grade_policy에 없는 등급이다: " + gradeCode));
  }

  private static boolean isGradeTarget(MemberGradeLock member, LocalDate targetDate) {
    LocalDate lockedUntil = member.gradeLockedUntil();
    return member.memberType() == MemberType.USER
        && (member.status() == MemberStatus.ACTIVE || member.status() == MemberStatus.SUSPENDED)
        && (lockedUntil == null || lockedUntil.isBefore(targetDate));
  }

  @Transactional(readOnly = true)
  public PageResponse<GradeHistoryItem> getHistory(Long memberId, PageRequest page) {
    List<GradeHistoryItem> content =
        mapper.findByMemberId(memberId, page.size(), page.offset()).stream()
            .map(GradeService::toItem)
            .toList();
    return PageResponse.of(content, page, () -> mapper.countByMemberId(memberId));
  }

  private static GradeHistoryItem toItem(GradeHistoryRow row) {
    return new GradeHistoryItem(
        row.id(),
        row.beforeGrade(),
        row.afterGrade(),
        row.changeType(),
        row.reason(),
        row.lockedUntil(),
        row.createdAt().atZone(ClockConfig.SERVICE_ZONE).toOffsetDateTime());
  }

  private static BusinessException invalid(String field, String message) {
    return new BusinessException(
        ErrorCode.INVALID_INPUT,
        ErrorCode.INVALID_INPUT.message(),
        List.of(new FieldError(field, message)));
  }
}
