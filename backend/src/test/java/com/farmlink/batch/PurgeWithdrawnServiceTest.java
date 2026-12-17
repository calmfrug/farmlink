package com.farmlink.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.farmlink.batch.service.PurgeWithdrawnService;
import com.farmlink.job.service.JobService;
import com.farmlink.member.service.MemberService;
import com.farmlink.notification.service.NotificationService;
import com.farmlink.notification.service.PushSubscriptionService;
import com.farmlink.review.service.ReviewService;
import com.farmlink.seeker.service.FavoriteWorkerService;
import com.farmlink.seeker.service.JobOfferService;
import com.farmlink.seeker.service.SeekerPostService;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

class PurgeWithdrawnServiceTest {

  private static final Long MEMBER_ID = 7L;
  private static final LocalDate TARGET_DATE = LocalDate.of(2031, 3, 31);

  private final JobService jobService = mock(JobService.class);
  private final MemberService memberService = mock(MemberService.class);
  private final JobOfferService jobOfferService = mock(JobOfferService.class);
  private final FavoriteWorkerService favoriteWorkerService = mock(FavoriteWorkerService.class);
  private final SeekerPostService seekerPostService = mock(SeekerPostService.class);
  private final ReviewService reviewService = mock(ReviewService.class);
  private final NotificationService notificationService = mock(NotificationService.class);
  private final PushSubscriptionService pushSubscriptionService =
      mock(PushSubscriptionService.class);
  private final PurgeWithdrawnService service =
      new PurgeWithdrawnService(
          jobService,
          memberService,
          jobOfferService,
          favoriteWorkerService,
          seekerPostService,
          reviewService,
          notificationService,
          pushSubscriptionService);

  @Test
  @DisplayName("[PRV-04] purge는 공고를 먼저 잠그고 회원을 잠근 뒤 도메인별 파기 메서드를 정해진 순서로 불러 markPurged로 끝낸다")
  void locksPostsThenMemberAndPurgesInOrder() {
    List<Long> postIds = List.of(11L, 13L);
    when(jobService.lockPostsOfPoster(MEMBER_ID)).thenReturn(postIds);
    when(memberService.lockForPurge(MEMBER_ID, TARGET_DATE)).thenReturn(true);

    boolean purged = service.purge(MEMBER_ID, TARGET_DATE);

    assertThat(purged).isTrue();
    InOrder order =
        inOrder(
            jobService,
            memberService,
            jobOfferService,
            favoriteWorkerService,
            seekerPostService,
            reviewService,
            notificationService,
            pushSubscriptionService);
    order.verify(jobService).lockPostsOfPoster(MEMBER_ID);
    order.verify(memberService).lockForPurge(MEMBER_ID, TARGET_DATE);
    order.verify(jobOfferService).clearMessagesOf(MEMBER_ID);
    order.verify(favoriteWorkerService).deleteOf(MEMBER_ID);
    order.verify(jobService).clearPosts(postIds);
    order.verify(jobService).clearQuestionsOf(MEMBER_ID);
    order.verify(seekerPostService).clearIntroOf(MEMBER_ID);
    order.verify(reviewService).clearCommentsBy(MEMBER_ID);
    order.verify(notificationService).deleteOf(MEMBER_ID);
    order.verify(pushSubscriptionService).deleteOf(MEMBER_ID);
    order.verify(memberService).markPurged(MEMBER_ID);
  }

  @Test
  @DisplayName("[PRV-04] lockForPurge가 false를 돌려주면 purge는 false를 돌려주고 어떤 도메인 변경 메서드도 부르지 않는다")
  void returnsFalseAndSkipsChangesWhenNotPurgeTarget() {
    when(jobService.lockPostsOfPoster(MEMBER_ID)).thenReturn(List.of(11L));
    when(memberService.lockForPurge(MEMBER_ID, TARGET_DATE)).thenReturn(false);

    boolean purged = service.purge(MEMBER_ID, TARGET_DATE);

    assertThat(purged).isFalse();
    verify(jobOfferService, never()).clearMessagesOf(MEMBER_ID);
    verify(favoriteWorkerService, never()).deleteOf(MEMBER_ID);
    verify(jobService, never()).clearPosts(List.of(11L));
    verify(jobService, never()).clearQuestionsOf(MEMBER_ID);
    verify(seekerPostService, never()).clearIntroOf(MEMBER_ID);
    verify(reviewService, never()).clearCommentsBy(MEMBER_ID);
    verify(notificationService, never()).deleteOf(MEMBER_ID);
    verify(pushSubscriptionService, never()).deleteOf(MEMBER_ID);
    verify(memberService, never()).markPurged(MEMBER_ID);
  }
}
