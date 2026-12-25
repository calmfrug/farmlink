package com.farmlink.member;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.farmlink.admin.service.AdminAccessLogService;
import com.farmlink.common.code.service.CommonCodeService;
import com.farmlink.common.dto.ReasonRequest;
import com.farmlink.member.domain.Member;
import com.farmlink.member.domain.MemberHistoryAction;
import com.farmlink.member.domain.MemberLock;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.domain.MemberType;
import com.farmlink.member.mapper.MemberHistoryMapper;
import com.farmlink.member.mapper.MemberMapper;
import com.farmlink.member.service.MemberAdminService;
import com.farmlink.member.service.MemberService;
import com.farmlink.support.PasswordAttempts;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.context.ApplicationEventPublisher;
import tools.jackson.databind.json.JsonMapper;

class AdminMemberDismissPasswordResetServiceTest {

  private static final long TARGET_ID = 9L;
  private static final long ADMIN_ID = 3L;
  private static final String REASON = "요청을 확인했으나 본인 확인이 되지 않아 무시함";
  private static final Clock FIXED =
      Clock.fixed(Instant.parse("2030-01-02T03:04:05Z"), ZoneId.of("Asia/Seoul"));
  private static final LocalDateTime NOW = LocalDateTime.of(2030, 1, 2, 12, 4, 5);

  private final MemberMapper mapper = mock(MemberMapper.class);
  private final MemberHistoryMapper historyMapper = mock(MemberHistoryMapper.class);
  private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
  private final CommonCodeService commonCodeService = mock(CommonCodeService.class);
  private final MemberService memberService =
      new MemberService(
          mapper,
          historyMapper,
          commonCodeService,
          FIXED,
          List.of(),
          events,
          new AdminOtpProperties(false));
  private final MemberAdminService service =
      new MemberAdminService(
          mapper,
          historyMapper,
          memberService,
          commonCodeService,
          JsonMapper.builder().build(),
          FIXED,
          events,
          mock(AdminAccessLogService.class),
          PasswordAttempts.limiter());

  @Test
  @DisplayName(
      "[MEM-12] dismissPasswordReset은 관리자 FOR SHARE·대상 FOR UPDATE 잠금(lockMixed)을 UPDATE보다 먼저 하고, 그 뒤 changes 없는 RESET_DISMISS 이력을 남긴다")
  void locksBeforeUpdate() {
    when(mapper.lockRowForUpdate(TARGET_ID))
        .thenReturn(new MemberLock(TARGET_ID, MemberType.USER, MemberStatus.ACTIVE));
    when(mapper.lockRowForShare(ADMIN_ID))
        .thenReturn(new MemberLock(ADMIN_ID, MemberType.ADMIN, MemberStatus.ACTIVE));
    Member member = mock(Member.class);
    when(member.getPasswordResetRequestedAt()).thenReturn(NOW.minusDays(1));
    when(mapper.findById(TARGET_ID)).thenReturn(member);

    service.dismissPasswordReset(TARGET_ID, new ReasonRequest(REASON), ADMIN_ID);

    InOrder order = inOrder(mapper, historyMapper);
    order.verify(mapper).lockRowForShare(ADMIN_ID);
    order.verify(mapper).lockRowForUpdate(TARGET_ID);
    order.verify(mapper).findById(TARGET_ID);
    order.verify(mapper).clearPasswordResetRequested(TARGET_ID);
    order
        .verify(historyMapper)
        .insert(
            eq(TARGET_ID),
            eq(ADMIN_ID),
            eq(MemberHistoryAction.RESET_DISMISS),
            eq(null),
            eq(REASON),
            eq(NOW));
  }
}
