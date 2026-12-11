package com.farmlink.grade.service;

import com.farmlink.common.config.ClockConfig;
import com.farmlink.common.dto.PageRequest;
import com.farmlink.common.dto.PageResponse;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.common.exception.FieldError;
import com.farmlink.grade.domain.GradeChangeType;
import com.farmlink.grade.domain.GradeHistoryRow;
import com.farmlink.grade.dto.GradeAssignRequest;
import com.farmlink.grade.dto.GradeChangeResult;
import com.farmlink.grade.dto.GradeHistoryItem;
import com.farmlink.grade.mapper.GradeMapper;
import com.farmlink.member.domain.MemberLock;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.domain.MemberType;
import com.farmlink.member.dto.MemberAdminDetail;
import com.farmlink.member.dto.MemberMe;
import com.farmlink.member.service.MemberAdminService;
import com.farmlink.member.service.MemberService;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GradeService {

  private static final String LOCKED_UNTIL_MESSAGE = "만료일은 오늘 다음 날 이후로 고르세요.";
  private static final LocalDate DATE_MAX = LocalDate.of(9999, 12, 31);
  private static final String DATE_RANGE_MESSAGE = "선택할 수 없는 날짜입니다. 날짜를 다시 고르세요.";
  private static final String UNSELECTABLE_MESSAGE = "선택할 수 없는 값입니다. 목록에서 다시 고르세요.";

  private final GradeMapper mapper;
  private final MemberService memberService;
  private final MemberAdminService memberAdminService;
  private final Clock clock;

  public GradeService(
      GradeMapper mapper,
      MemberService memberService,
      MemberAdminService memberAdminService,
      Clock clock) {
    this.mapper = mapper;
    this.memberService = memberService;
    this.memberAdminService = memberAdminService;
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
    return memberAdminService.get(memberId);
  }

  @Transactional(readOnly = true)
  public List<Long> findRecalculateTargets(LocalDate targetDate, long afterId, int limit) {
    return List.of();
  }

  @Transactional
  public GradeChangeResult recalculate(Long memberId, LocalDate targetDate) {
    return GradeChangeResult.skipped(memberId);
  }

  @Transactional(readOnly = true)
  public PageResponse<GradeHistoryItem> getHistory(Long memberId, PageRequest page) {
    List<GradeHistoryItem> content =
        mapper.findByMemberId(memberId, page.size(), page.offset()).stream()
            .map(GradeService::toItem)
            .toList();
    return PageResponse.of(content, page, mapper.countByMemberId(memberId));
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
