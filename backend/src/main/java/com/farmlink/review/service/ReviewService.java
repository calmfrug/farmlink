package com.farmlink.review.service;

import com.farmlink.application.domain.ApplicationStatus;
import com.farmlink.application.domain.ReviewEligibility;
import com.farmlink.application.dto.ApplicationParties;
import com.farmlink.application.service.ApplicationService;
import com.farmlink.common.config.ClockConfig;
import com.farmlink.common.dto.PageRequest;
import com.farmlink.common.dto.PageResponse;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.job.dto.Viewer;
import com.farmlink.job.service.JobService;
import com.farmlink.member.domain.MemberLock;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.service.MemberService;
import com.farmlink.review.domain.Review;
import com.farmlink.review.domain.ReviewRow;
import com.farmlink.review.dto.ReviewItem;
import com.farmlink.review.dto.ReviewRequest;
import com.farmlink.review.mapper.ReviewMapper;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReviewService {

  static final String WITHDRAWN_NAME = "탈퇴회원";

  private final ReviewMapper mapper;
  private final ApplicationService applicationService;
  private final MemberService memberService;
  private final JobService jobService;
  private final Clock clock;

  public ReviewService(
      ReviewMapper mapper,
      ApplicationService applicationService,
      MemberService memberService,
      JobService jobService,
      Clock clock) {
    this.mapper = mapper;
    this.applicationService = applicationService;
    this.memberService = memberService;
    this.jobService = jobService;
    this.clock = clock;
  }

  @Transactional
  public ReviewItem create(Long applicationId, Long reviewerId, ReviewRequest request) {
    ApplicationParties peeked = applicationService.peekParties(applicationId);
    boolean reviewerIsPoster = reviewerId.equals(peeked.posterId());
    if (!reviewerIsPoster && !reviewerId.equals(peeked.workerId())) {
      jobService.requireViewable(peeked.jobPostId(), new Viewer(reviewerId, false));
      throw new BusinessException(ErrorCode.FORBIDDEN);
    }
    List<MemberLock> locks =
        memberService.lockForShare(List.of(peeked.posterId(), peeked.workerId()));
    requireActive(reviewerId, locks);
    ApplicationParties parties = applicationService.getParties(applicationId);
    LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    requireWritable(parties, reviewerIsPoster, now.toLocalDate());
    Long revieweeId = reviewerIsPoster ? parties.workerId() : parties.posterId();
    Review review =
        Review.write(
            applicationId, reviewerId, revieweeId, request.rating(), request.comment(), now);
    try {
      mapper.insert(review);
    } catch (DuplicateKeyException e) {
      throw new BusinessException(ErrorCode.DUPLICATE);
    }
    return toItem(mapper.findRowById(review.getId()));
  }

  @Transactional(readOnly = true)
  public PageResponse<ReviewItem> listReceived(Long memberId, PageRequest page) {
    if (!mapper.existsUser(memberId)) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    List<ReviewItem> content =
        mapper.findReceivedRows(memberId, page.size(), page.offset()).stream()
            .map(ReviewService::toItem)
            .toList();
    return PageResponse.of(content, page, mapper.countReceived(memberId));
  }

  private static void requireActive(Long memberId, List<MemberLock> locks) {
    boolean active =
        locks.stream().anyMatch(l -> l.id().equals(memberId) && l.status() == MemberStatus.ACTIVE);
    if (!active) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
  }

  private static void requireWritable(
      ApplicationParties parties, boolean reviewerIsPoster, LocalDate today) {
    ApplicationStatus status = parties.status();
    if (!ReviewEligibility.isReviewable(status)) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    if (!ReviewEligibility.mayReview(status, reviewerIsPoster)) {
      throw new BusinessException(ErrorCode.FORBIDDEN);
    }
    if (!ReviewEligibility.isWindowOpen(parties.finishedAt(), today)) {
      throw new BusinessException(ErrorCode.REVIEW_WINDOW_CLOSED);
    }
  }

  private static ReviewItem toItem(ReviewRow row) {
    String reviewerName =
        row.reviewerStatus() == MemberStatus.WITHDRAWN ? WITHDRAWN_NAME : row.reviewerName();
    return new ReviewItem(
        row.id(),
        row.applicationId(),
        row.reviewerId(),
        reviewerName,
        row.rating(),
        row.comment(),
        row.createdAt().atZone(ClockConfig.SERVICE_ZONE).toOffsetDateTime());
  }
}
