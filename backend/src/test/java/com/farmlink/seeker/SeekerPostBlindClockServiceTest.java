package com.farmlink.seeker;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.farmlink.common.code.service.CommonCodeService;
import com.farmlink.job.domain.WageType;
import com.farmlink.member.service.MemberService;
import com.farmlink.notification.service.NotificationService;
import com.farmlink.seeker.domain.SeekerPost;
import com.farmlink.seeker.domain.SeekerPostRow;
import com.farmlink.seeker.domain.SeekerPostStatus;
import com.farmlink.seeker.mapper.SeekerPostMapper;
import com.farmlink.seeker.service.SeekerPostService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class SeekerPostBlindClockServiceTest {

  private static final Clock FIXED =
      Clock.fixed(Instant.parse("2031-04-01T03:00:00Z"), ZoneId.of("Asia/Seoul"));
  private static final LocalDateTime NOW = LocalDateTime.of(2031, 4, 1, 12, 0, 0);
  private static final long POST_ID = 5L;

  private final SeekerPostMapper mapper = mock(SeekerPostMapper.class);
  private final SeekerPostService service =
      new SeekerPostService(
          mapper,
          mock(MemberService.class),
          mock(CommonCodeService.class),
          mock(NotificationService.class),
          FIXED);

  @Test
  @DisplayName("[RPT-09] 다시 보이기는 고정 시계의 처리 시각을 blind_cleared_at으로 매퍼에 넘긴다")
  void unblindPassesNowFromClock() {
    when(mapper.findByIdForUpdate(POST_ID)).thenReturn(blindedPost());
    when(mapper.findDetailRow(POST_ID, LocalDate.of(2031, 4, 1))).thenReturn(row());

    service.unblind(POST_ID, 1L);

    verify(mapper).unblindPost(POST_ID, NOW);
  }

  @Test
  @DisplayName("[BAT-01] 검토 기한 복원은 targetDate - 6일 0시 이전에 가려진 구직 글을 찾고 고정 시계의 처리 시각으로 다시 보이게 한다")
  void restoreExpiredBlindsPassesDeadlineAndNow() {
    when(mapper.findExpiredBlindIds(LocalDateTime.of(2031, 3, 25, 0, 0)))
        .thenReturn(List.of(POST_ID));
    when(mapper.findByIdForUpdate(POST_ID)).thenReturn(blindedPost());

    int restored = service.restoreExpiredBlinds(LocalDate.of(2031, 3, 31));

    assertThat(restored).isEqualTo(1);
    verify(mapper).unblindPost(POST_ID, NOW);
  }

  @Test
  @DisplayName("[BAT-01] 잠근 뒤 읽은 구직 글이 HIDDEN이면 복원은 UPDATE하지 않고 반환 건수에서 뺀다")
  void restoreExpiredBlindsSkipsHiddenAfterLock() {
    SeekerPost post = blindedPost();
    ReflectionTestUtils.setField(post, "status", SeekerPostStatus.HIDDEN);
    when(mapper.findExpiredBlindIds(any())).thenReturn(List.of(POST_ID));
    when(mapper.findByIdForUpdate(POST_ID)).thenReturn(post);

    int restored = service.restoreExpiredBlinds(LocalDate.of(2031, 3, 31));

    assertThat(restored).isZero();
    verify(mapper, never()).unblindPost(anyLong(), any());
  }

  private static SeekerPost blindedPost() {
    SeekerPost post = new SeekerPost();
    ReflectionTestUtils.setField(post, "id", POST_ID);
    ReflectionTestUtils.setField(post, "memberId", 7L);
    ReflectionTestUtils.setField(post, "title", "제목");
    ReflectionTestUtils.setField(post, "status", SeekerPostStatus.OPEN);
    ReflectionTestUtils.setField(post, "blindedAt", LocalDateTime.of(2031, 3, 20, 10, 0));
    return post;
  }

  private static SeekerPostRow row() {
    return new SeekerPostRow(
        POST_ID,
        "제목",
        "47",
        "경북",
        null,
        null,
        120000,
        WageType.DAILY,
        null,
        LocalDate.of(2031, 4, 3),
        LocalDate.of(2031, 4, 3),
        1,
        SeekerPostStatus.OPEN,
        null,
        null,
        LocalDateTime.of(2031, 3, 10, 12, 0),
        7L,
        "김농부",
        "SPROUT",
        0,
        0,
        0,
        0,
        null);
  }
}
