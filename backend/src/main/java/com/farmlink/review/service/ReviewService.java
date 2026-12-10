package com.farmlink.review.service;

import com.farmlink.application.service.ApplicationService;
import com.farmlink.common.dto.PageRequest;
import com.farmlink.common.dto.PageResponse;
import com.farmlink.job.service.JobService;
import com.farmlink.member.service.MemberService;
import com.farmlink.review.dto.ReviewItem;
import com.farmlink.review.dto.ReviewRequest;
import com.farmlink.review.mapper.ReviewMapper;
import java.time.Clock;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReviewService {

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
    return null;
  }

  @Transactional(readOnly = true)
  public PageResponse<ReviewItem> listReceived(Long memberId, PageRequest page) {
    return PageResponse.of(List.of(), page, 0);
  }
}
