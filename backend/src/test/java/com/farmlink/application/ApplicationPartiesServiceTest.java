package com.farmlink.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.farmlink.application.domain.ApplicationStatus;
import com.farmlink.application.dto.ApplicationParties;
import com.farmlink.application.mapper.ApplicationMapper;
import com.farmlink.application.service.ApplicationBackfillService;
import com.farmlink.application.service.ApplicationItemConverter;
import com.farmlink.application.service.ApplicationService;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.job.service.JobService;
import com.farmlink.member.service.MemberService;
import com.farmlink.notification.service.NotificationService;
import com.farmlink.settlement.service.SettlementService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.transaction.support.TransactionOperations;

class ApplicationPartiesServiceTest {

  private static final long APPLICATION_ID = 3L;

  private final ApplicationMapper mapper = mock(ApplicationMapper.class);
  private final ApplicationService service =
      new ApplicationService(
          mapper,
          mock(JobService.class),
          mock(MemberService.class),
          mock(SettlementService.class),
          mock(NotificationService.class),
          mock(ApplicationBackfillService.class),
          new StaticListableBeanFactory(Map.of())
              .getBeanProvider(com.farmlink.common.block.MemberBlockPolicy.class),
          new ApplicationItemConverter(),
          TransactionOperations.withoutTransaction(),
          Clock.fixed(Instant.parse("2031-04-01T03:00:00Z"), ZoneId.of("Asia/Seoul")));

  @Test
  @DisplayName("[REV-01] peekParties는 잠금 없는 읽기 값을 그대로 주고 지원이 없으면 404 NOT_FOUND다")
  void peekPartiesReadsWithoutLock() {
    ApplicationParties peeked = new ApplicationParties(APPLICATION_ID, 7L, 9L, 5L, null, null);
    when(mapper.findPartiesById(APPLICATION_ID)).thenReturn(peeked);

    assertThat(service.peekParties(APPLICATION_ID)).isSameAs(peeked);
    assertThatThrownBy(() -> service.peekParties(404L))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.NOT_FOUND));
  }

  @Test
  @DisplayName("[REV-01] getParties는 FOR SHARE로 읽은 상태와 finishedAt을 주고 지원이 없으면 404 NOT_FOUND다")
  void getPartiesReadsWithShareLock() {
    ApplicationParties locked =
        new ApplicationParties(
            APPLICATION_ID,
            7L,
            9L,
            5L,
            ApplicationStatus.COMPLETED,
            LocalDateTime.of(2031, 3, 30, 18, 0));
    when(mapper.findPartiesByIdForShare(APPLICATION_ID)).thenReturn(locked);

    assertThat(service.getParties(APPLICATION_ID)).isSameAs(locked);
    assertThatThrownBy(() -> service.getParties(404L))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.NOT_FOUND));
  }
}
