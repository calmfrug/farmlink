package com.farmlink.batch.service;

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
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PurgeWithdrawnService {

  private final JobService jobService;
  private final MemberService memberService;
  private final JobOfferService jobOfferService;
  private final FavoriteWorkerService favoriteWorkerService;
  private final SeekerPostService seekerPostService;
  private final ReviewService reviewService;
  private final NotificationService notificationService;
  private final PushSubscriptionService pushSubscriptionService;

  public PurgeWithdrawnService(
      JobService jobService,
      MemberService memberService,
      JobOfferService jobOfferService,
      FavoriteWorkerService favoriteWorkerService,
      SeekerPostService seekerPostService,
      ReviewService reviewService,
      NotificationService notificationService,
      PushSubscriptionService pushSubscriptionService) {
    this.jobService = jobService;
    this.memberService = memberService;
    this.jobOfferService = jobOfferService;
    this.favoriteWorkerService = favoriteWorkerService;
    this.seekerPostService = seekerPostService;
    this.reviewService = reviewService;
    this.notificationService = notificationService;
    this.pushSubscriptionService = pushSubscriptionService;
  }

  @Transactional
  public boolean purge(Long memberId, LocalDate targetDate) {
    List<Long> postIds = jobService.lockPostsOfPoster(memberId);
    if (!memberService.lockForPurge(memberId, targetDate)) {
      return false;
    }
    jobOfferService.clearMessagesOf(memberId);
    favoriteWorkerService.deleteOf(memberId);
    jobService.clearPosts(postIds);
    jobService.clearQuestionsOf(memberId);
    seekerPostService.clearIntroOf(memberId);
    reviewService.clearCommentsBy(memberId);
    notificationService.deleteOf(memberId);
    pushSubscriptionService.deleteOf(memberId);
    memberService.markPurged(memberId);
    return true;
  }
}
