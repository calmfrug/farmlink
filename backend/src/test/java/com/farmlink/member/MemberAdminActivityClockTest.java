package com.farmlink.member;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.farmlink.common.code.service.CommonCodeService;
import com.farmlink.member.domain.Member;
import com.farmlink.member.domain.MemberActivityRow;
import com.farmlink.member.mapper.MemberHistoryMapper;
import com.farmlink.member.mapper.MemberMapper;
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
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;
import tools.jackson.databind.json.JsonMapper;

class MemberAdminActivityClockTest {

  private static final Clock FIXED =
      Clock.fixed(Instant.parse("2031-04-01T03:00:00Z"), ZoneId.of("Asia/Seoul"));
  private static final long MEMBER_ID = 9L;

  private final MemberMapper mapper = mock(MemberMapper.class);
  private final MemberAdminService service =
      new MemberAdminService(
          mapper,
          mock(MemberHistoryMapper.class),
          new MemberService(
              mapper,
              mock(MemberHistoryMapper.class),
              mock(CommonCodeService.class),
              mock(PasswordEncoder.class),
              FIXED,
              List.of(),
              event -> {}),
          mock(CommonCodeService.class),
          JsonMapper.builder().build(),
          FIXED,
          mock(ApplicationEventPublisher.class));

  @Test
  @DisplayName("[GRD-07] 관리자 회원 상세는 고정 시계의 오늘을 통계 집계 기준일로 매퍼에 넘긴다")
  void getPassesTodayFromClock() {
    Member member = mock(Member.class);
    when(member.getCreatedAt()).thenReturn(LocalDateTime.of(2031, 3, 1, 9, 0));
    when(mapper.findById(MEMBER_ID)).thenReturn(member);
    when(mapper.findActivity(MEMBER_ID, LocalDate.of(2031, 4, 1)))
        .thenReturn(new MemberActivityRow(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0));

    service.get(MEMBER_ID);

    verify(mapper).findActivity(MEMBER_ID, LocalDate.of(2031, 4, 1));
  }
}
