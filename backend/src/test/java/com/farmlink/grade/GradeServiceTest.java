package com.farmlink.grade;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.grade.domain.GradeChangeType;
import com.farmlink.grade.dto.GradeAssignRequest;
import com.farmlink.grade.mapper.GradeMapper;
import com.farmlink.grade.service.GradeService;
import com.farmlink.member.domain.MemberLock;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.domain.MemberType;
import com.farmlink.member.dto.MemberMe;
import com.farmlink.member.service.MemberAdminService;
import com.farmlink.member.service.MemberService;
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

  private final GradeMapper mapper = mock(GradeMapper.class);
  private final MemberService memberService = mock(MemberService.class);
  private final MemberAdminService memberAdminService = mock(MemberAdminService.class);
  private final GradeService service =
      new GradeService(mapper, memberService, memberAdminService, FIXED);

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
