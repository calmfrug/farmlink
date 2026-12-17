package com.farmlink.seeker;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.farmlink.common.block.MemberBlockPolicy;
import com.farmlink.common.dto.PageRequest;
import com.farmlink.common.dto.PageResponse;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.member.domain.MemberLock;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.domain.MemberType;
import com.farmlink.member.service.MemberService;
import com.farmlink.seeker.domain.FavoriteWorker;
import com.farmlink.seeker.domain.FavoriteWorkerRow;
import com.farmlink.seeker.dto.FavoriteWorkerItem;
import com.farmlink.seeker.dto.JobOfferItem;
import com.farmlink.seeker.dto.JobOfferRequest;
import com.farmlink.seeker.mapper.FavoriteWorkerMapper;
import com.farmlink.seeker.service.FavoriteWorkerService;
import com.farmlink.seeker.service.JobOfferService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

class FavoriteWorkerServiceTest {

  private static final long POSTER_ID = 7L;
  private static final long WORKER_ID = 9L;
  private static final Clock CLOCK =
      Clock.fixed(Instant.parse("2031-03-10T03:00:00Z"), ZoneId.of("Asia/Seoul"));
  private static final LocalDate TODAY = LocalDate.of(2031, 3, 10);

  private final FavoriteWorkerMapper mapper = mock(FavoriteWorkerMapper.class);
  private final MemberService memberService = mock(MemberService.class);
  private final JobOfferService jobOfferService = mock(JobOfferService.class);
  private final MemberBlockPolicy blockPolicy = mock(MemberBlockPolicy.class);
  private final FavoriteWorkerService service =
      new FavoriteWorkerService(
          mapper,
          memberService,
          jobOfferService,
          new StaticListableBeanFactory(Map.of("blockPolicy", blockPolicy))
              .getBeanProvider(MemberBlockPolicy.class),
          CLOCK);

  @Test
  @DisplayName(
      "[SEK-06] 담기는 구인자·작업자 lockForShare, 차단 확인, INSERT 순서로 호출하고 고정 시계의 시각을 created_at에 남긴다")
  void addLocksChecksBlockThenInsertsInOrder() {
    when(memberService.lockForShare(List.of(POSTER_ID, WORKER_ID), POSTER_ID))
        .thenReturn(
            List.of(
                new MemberLock(POSTER_ID, MemberType.USER, MemberStatus.ACTIVE),
                new MemberLock(WORKER_ID, MemberType.USER, MemberStatus.ACTIVE)));
    when(mapper.existsCompletedApplication(POSTER_ID, WORKER_ID)).thenReturn(true);
    when(blockPolicy.isBlocked(POSTER_ID, WORKER_ID)).thenReturn(false);
    when(mapper.findRowById(any(), eq(TODAY))).thenReturn(row());

    service.add(POSTER_ID, WORKER_ID);

    InOrder order = inOrder(memberService, blockPolicy, mapper);
    order.verify(memberService).lockForShare(List.of(POSTER_ID, WORKER_ID), POSTER_ID);
    order.verify(blockPolicy).isBlocked(POSTER_ID, WORKER_ID);
    order.verify(mapper).insert(any());
    ArgumentCaptor<FavoriteWorker> inserted = ArgumentCaptor.forClass(FavoriteWorker.class);
    verify(mapper).insert(inserted.capture());
    assertThat(inserted.getValue().getPosterId()).isEqualTo(POSTER_ID);
    assertThat(inserted.getValue().getWorkerId()).isEqualTo(WORKER_ID);
    assertThat(inserted.getValue().getCreatedAt()).isEqualTo(LocalDateTime.of(2031, 3, 10, 12, 0));
  }

  @Test
  @DisplayName("[SEK-07] 담지 않은 작업자에게 제안하면 404 NOT_FOUND이고 제안 서비스를 부르지 않는다")
  void offerToNotFavoritedWorkerIsNotFound() {
    JobOfferRequest request = new JobOfferRequest(5L, List.of(LocalDate.of(2031, 3, 15)), null);
    when(mapper.existsFavorite(POSTER_ID, WORKER_ID)).thenReturn(false);

    assertThatThrownBy(() -> service.offer(WORKER_ID, POSTER_ID, request))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.NOT_FOUND));
    verify(jobOfferService, never()).offerWithoutSeekerPost(WORKER_ID, POSTER_ID, request);
  }

  @Test
  @DisplayName("[SEK-07] 담은 작업자에게 제안하면 잠금을 더하지 않고 seeker_post_id 없이 제안 서비스에 넘긴다")
  void offerToFavoritedWorkerDelegatesWithoutSeekerPost() {
    JobOfferRequest request = new JobOfferRequest(5L, List.of(LocalDate.of(2031, 3, 15)), null);
    JobOfferItem item = mock(JobOfferItem.class);
    when(mapper.existsFavorite(POSTER_ID, WORKER_ID)).thenReturn(true);
    when(jobOfferService.offerWithoutSeekerPost(WORKER_ID, POSTER_ID, request)).thenReturn(item);

    assertThat(service.offer(WORKER_ID, POSTER_ID, request)).isSameAs(item);
    verify(memberService, never()).lockForShare(any(), any());
  }

  @Test
  @DisplayName("[SEK-07] 담은 작업자 제안에서 협력 서비스가 FORBIDDEN을 던지면 그대로 나가고 저장하지 않는다")
  void offerDelegatedForbiddenIsPropagated() {
    JobOfferRequest request = new JobOfferRequest(5L, List.of(LocalDate.of(2031, 3, 15)), null);
    when(mapper.existsFavorite(POSTER_ID, WORKER_ID)).thenReturn(true);
    when(jobOfferService.offerWithoutSeekerPost(WORKER_ID, POSTER_ID, request))
        .thenThrow(new BusinessException(ErrorCode.FORBIDDEN));

    assertThatThrownBy(() -> service.offer(WORKER_ID, POSTER_ID, request))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.FORBIDDEN));

    verify(mapper, never()).insert(any());
  }

  @Test
  @DisplayName("[SEK-06] 목록은 고정 시계의 오늘을 조회 조건으로 넘기고 빈 결과의 totalElements는 0이다")
  void listUsesFixedClockToday() {
    when(mapper.findRows(POSTER_ID, TODAY, 20, 0)).thenReturn(List.of());
    when(mapper.countRows(POSTER_ID)).thenReturn(0L);

    PageResponse<FavoriteWorkerItem> result = service.list(POSTER_ID, new PageRequest(0, 20));

    assertThat(result.content()).isEmpty();
    assertThat(result.totalElements()).isZero();
  }

  private static FavoriteWorkerRow row() {
    return new FavoriteWorkerRow(
        WORKER_ID,
        "김농부",
        "SPROUT",
        MemberStatus.ACTIVE,
        0,
        0,
        1,
        0,
        1,
        LocalDate.of(2031, 3, 8),
        LocalDateTime.of(2031, 3, 10, 12, 0));
  }
}
