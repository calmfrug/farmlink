package com.farmlink.settlement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.notification.service.NotificationService;
import com.farmlink.settlement.domain.SettlementRow;
import com.farmlink.settlement.domain.SettlementStatus;
import com.farmlink.settlement.dto.SettlementItem;
import com.farmlink.settlement.mapper.SettlementMapper;
import com.farmlink.settlement.service.SettlementService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class SettlementMarkPaidServiceTest {

  private static final Clock CLOCK =
      Clock.fixed(Instant.parse("2031-04-01T09:00:00.789Z"), ZoneId.of("Asia/Seoul"));
  private static final LocalDateTime PAID_AT = LocalDateTime.of(2031, 4, 1, 18, 0, 0);

  private final SettlementMapper mapper = mock(SettlementMapper.class);
  private final SettlementService service =
      new SettlementService(mapper, mock(NotificationService.class), CLOCK);

  @Test
  @DisplayName("[PAY-02] 구인자가 아닌 회원이 지급 완료를 표시하면 FORBIDDEN이고 갱신하지 않는다")
  void nonPosterIsForbidden() {
    when(mapper.findByIdForUpdate(5L)).thenReturn(row(SettlementStatus.UNPAID, null));

    assertThatThrownBy(() -> service.markPaid(5L, 9L))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.FORBIDDEN));
    verify(mapper, never()).markPaid(5L, PAID_AT);
  }

  @Test
  @DisplayName("[PAY-02] 지급 완료 표시는 Clock의 지금을 초 단위로 버린 시각을 paid_at으로 기록한다")
  void paidAtComesFromClock() {
    when(mapper.findByIdForUpdate(5L)).thenReturn(row(SettlementStatus.UNPAID, null));
    when(mapper.markPaid(5L, PAID_AT)).thenReturn(1);
    when(mapper.findById(5L)).thenReturn(row(SettlementStatus.PAID, PAID_AT));

    SettlementItem item = service.markPaid(5L, 7L);

    verify(mapper).markPaid(5L, PAID_AT);
    assertThat(item.status()).isEqualTo(SettlementStatus.PAID);
  }

  @Test
  @DisplayName("[PAY-02] 지급 완료가 바꾼 행이 없으면 예외를 던져 되돌린다")
  void unchangedRowFails() {
    when(mapper.findByIdForUpdate(5L)).thenReturn(row(SettlementStatus.UNPAID, null));
    when(mapper.findById(5L)).thenReturn(row(SettlementStatus.PAID, PAID_AT));
    when(mapper.markPaid(5L, PAID_AT)).thenReturn(0);

    assertThatThrownBy(() -> service.markPaid(5L, 7L)).isInstanceOf(IllegalStateException.class);
  }

  private static SettlementRow row(SettlementStatus status, LocalDateTime paidAt) {
    return new SettlementRow(
        5L,
        3L,
        4L,
        "사과 수확",
        7L,
        "구인자",
        8L,
        "작업자",
        120000,
        null,
        null,
        1,
        120000,
        status,
        paidAt,
        LocalDateTime.of(2031, 4, 1, 9, 0));
  }
}
