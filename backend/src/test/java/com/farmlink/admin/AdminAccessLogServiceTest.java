package com.farmlink.admin;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.farmlink.admin.domain.AccessAction;
import com.farmlink.admin.mapper.AdminAccessLogMapper;
import com.farmlink.admin.service.AdminAccessLogService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class AdminAccessLogServiceTest {

  private final AdminAccessLogMapper mapper = mock(AdminAccessLogMapper.class);
  private final AdminAccessLogService service =
      new AdminAccessLogService(
          mapper, Clock.fixed(Instant.parse("2031-04-01T03:04:05.987Z"), ZoneId.of("Asia/Seoul")));

  @Test
  @DisplayName("[PRV-03] record는 고정 시계의 초 단위로 자른 시각으로 관리자·행위·대상·요약을 한 행 남긴다")
  void recordUsesFixedClockTruncatedToSeconds() {
    service.record(3L, AccessAction.MEMBER_VIEW, 9L, null);

    verify(mapper)
        .insert(3L, AccessAction.MEMBER_VIEW, 9L, null, LocalDateTime.of(2031, 4, 1, 12, 4, 5));
  }
}
