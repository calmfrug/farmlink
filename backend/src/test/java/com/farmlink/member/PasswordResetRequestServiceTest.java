package com.farmlink.member;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.farmlink.common.code.service.CommonCodeService;
import com.farmlink.member.domain.MemberLock;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.domain.MemberType;
import com.farmlink.member.dto.PasswordResetRequest;
import com.farmlink.member.mapper.MemberHistoryMapper;
import com.farmlink.member.mapper.MemberMapper;
import com.farmlink.member.service.MemberService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.Mockito;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;

class PasswordResetRequestServiceTest {

  private static final long ID = 9L;
  private static final Clock FIXED =
      Clock.fixed(Instant.parse("2030-01-02T03:04:05Z"), ZoneId.of("Asia/Seoul"));
  private static final LocalDateTime NOW = LocalDateTime.of(2030, 1, 2, 12, 4, 5);

  private final MemberMapper mapper = mock(MemberMapper.class);
  private final MemberService service =
      new MemberService(
          mapper,
          mock(MemberHistoryMapper.class),
          mock(CommonCodeService.class),
          mock(PasswordEncoder.class),
          FIXED,
          List.of(),
          mock(ApplicationEventPublisher.class));

  @Test
  @DisplayName("[MEM-12] requestPasswordReset은 행을 FOR UPDATE로 잠근 뒤 Clock 시각을 id로 기록한다")
  void locksThenRecordsClockTime() {
    when(mapper.findIdByEmail("a@farm.com")).thenReturn(ID);
    when(mapper.lockRowForUpdate(ID))
        .thenReturn(new MemberLock(ID, MemberType.USER, MemberStatus.ACTIVE));

    service.requestPasswordReset(new PasswordResetRequest("a@farm.com"));

    InOrder order = Mockito.inOrder(mapper);
    order.verify(mapper).lockRowForUpdate(ID);
    order.verify(mapper).requestPasswordReset(ID, NOW);
  }

  @Test
  @DisplayName("[MEM-12] requestPasswordReset은 ADMIN이나 탈퇴 회원이면 기록하지 않는다")
  void skipsAdminAndWithdrawn() {
    when(mapper.findIdByEmail("a@farm.com")).thenReturn(ID);
    when(mapper.lockRowForUpdate(ID))
        .thenReturn(new MemberLock(ID, MemberType.ADMIN, MemberStatus.ACTIVE));
    service.requestPasswordReset(new PasswordResetRequest("a@farm.com"));

    when(mapper.lockRowForUpdate(ID))
        .thenReturn(new MemberLock(ID, MemberType.USER, MemberStatus.WITHDRAWN));
    service.requestPasswordReset(new PasswordResetRequest("a@farm.com"));

    verify(mapper, never()).requestPasswordReset(any(), any());
  }
}
