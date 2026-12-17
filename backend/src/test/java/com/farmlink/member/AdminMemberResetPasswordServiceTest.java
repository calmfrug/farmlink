package com.farmlink.member;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.farmlink.admin.service.AdminAccessLogService;
import com.farmlink.common.code.service.CommonCodeService;
import com.farmlink.common.dto.ReasonRequest;
import com.farmlink.member.domain.MemberHistoryAction;
import com.farmlink.member.domain.MemberLock;
import com.farmlink.member.domain.MemberPasswordResetEvent;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.domain.MemberType;
import com.farmlink.member.dto.TemporaryPassword;
import com.farmlink.member.mapper.MemberHistoryMapper;
import com.farmlink.member.mapper.MemberMapper;
import com.farmlink.member.service.MemberAdminService;
import com.farmlink.member.service.MemberService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;
import tools.jackson.databind.json.JsonMapper;

class AdminMemberResetPasswordServiceTest {

  private static final long TARGET_ID = 9L;
  private static final long ADMIN_ID = 3L;
  private static final String REASON = "회원이 비밀번호를 잊었다고 전화로 요청함";
  private static final Clock FIXED =
      Clock.fixed(Instant.parse("2030-01-02T03:04:05Z"), ZoneId.of("Asia/Seoul"));
  private static final LocalDateTime NOW = LocalDateTime.of(2030, 1, 2, 12, 4, 5);

  private final MemberMapper mapper = mock(MemberMapper.class);
  private final MemberHistoryMapper historyMapper = mock(MemberHistoryMapper.class);
  private final PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
  private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
  private final CommonCodeService commonCodeService = mock(CommonCodeService.class);
  private final MemberService memberService =
      new MemberService(
          mapper, historyMapper, commonCodeService, passwordEncoder, FIXED, List.of(), events);
  private final MemberAdminService service =
      new MemberAdminService(
          mapper,
          historyMapper,
          memberService,
          commonCodeService,
          JsonMapper.builder().build(),
          FIXED,
          events,
          mock(AdminAccessLogService.class));

  @Test
  @DisplayName(
      "[MEM-11] resetPassword는 관리자 FOR SHARE·대상 FOR UPDATE id 오름차순 잠금(lockMixed)을 비밀번호 UPDATE보다 먼저 하고, 그 뒤 changes 없는 PASSWORD_RESET 이력과 MemberPasswordResetEvent 순서다")
  void locksBeforeUpdate() {
    when(mapper.lockRowForUpdate(TARGET_ID))
        .thenReturn(new MemberLock(TARGET_ID, MemberType.USER, MemberStatus.ACTIVE));
    when(mapper.lockRowForShare(ADMIN_ID))
        .thenReturn(new MemberLock(ADMIN_ID, MemberType.ADMIN, MemberStatus.ACTIVE));
    when(passwordEncoder.encode(anyString())).thenReturn("hashed");

    TemporaryPassword result =
        service.resetPassword(TARGET_ID, new ReasonRequest(REASON), ADMIN_ID);

    InOrder order = inOrder(mapper, passwordEncoder, historyMapper, events);
    order.verify(mapper).lockRowForShare(ADMIN_ID);
    order.verify(mapper).lockRowForUpdate(TARGET_ID);
    order.verify(passwordEncoder).encode(result.temporaryPassword());
    order.verify(mapper).resetPassword(TARGET_ID, "hashed", NOW);
    order
        .verify(historyMapper)
        .insert(
            eq(TARGET_ID),
            eq(ADMIN_ID),
            eq(MemberHistoryAction.PASSWORD_RESET),
            eq(null),
            eq(REASON),
            eq(NOW));
    order.verify(events).publishEvent(new MemberPasswordResetEvent(TARGET_ID));
  }
}
