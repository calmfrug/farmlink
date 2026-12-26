package com.farmlink.settlement;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.farmlink.notification.service.NotificationService;
import com.farmlink.settlement.domain.SettlementInsert;
import com.farmlink.settlement.domain.SettlementRow;
import com.farmlink.settlement.domain.SettlementSource;
import com.farmlink.settlement.mapper.SettlementMapper;
import com.farmlink.settlement.service.SettlementService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class SettlementCreateClockTest {

  private static final Clock CLOCK =
      Clock.fixed(Instant.parse("2031-04-01T09:00:00.789Z"), ZoneId.of("Asia/Seoul"));

  private final SettlementMapper mapper = mock(SettlementMapper.class);
  private final SettlementService service =
      new SettlementService(mapper, mock(NotificationService.class), CLOCK);

  @Test
  @DisplayName("[PAY-01] 정산은 Clock의 지금을 초 단위로 버린 시각을 created_at으로 INSERT한다")
  void createdAtComesFromClock() {
    when(mapper.findSourceForShare(3L))
        .thenReturn(new SettlementSource(3L, 7L, 9L, 120000, null, null, null, 0, 2));
    when(mapper.findByApplicationId(3L))
        .thenReturn(
            null,
            new SettlementRow(
                1L,
                3L,
                4L,
                "사과 수확",
                7L,
                "구인자",
                9L,
                "작업자",
                120000,
                null,
                null,
                2,
                240000,
                null,
                null,
                LocalDateTime.of(2031, 4, 1, 18, 0)));

    service.createFor(3L);

    verify(mapper)
        .insert(3L, 7L, 9L, 120000, null, null, 2, 240000, LocalDateTime.of(2031, 4, 1, 18, 0, 0));
  }

  @Test
  @DisplayName("[PAY-01] createForAll은 Clock의 지금을 초 단위로 버린 시각을 created_at으로 여러 행 INSERT한다")
  void createForAllCreatedAtComesFromClock() {
    when(mapper.findSourcesForAll(Set.of(3L)))
        .thenReturn(List.of(new SettlementSource(3L, 7L, 9L, 120000, null, null, null, 0, 2)));

    service.createForAll(List.of(3L));

    verify(mapper)
        .insertAll(
            List.of(new SettlementInsert(3L, 7L, 9L, 120000, null, null, 2, 240000)),
            LocalDateTime.of(2031, 4, 1, 18, 0, 0));
  }
}
