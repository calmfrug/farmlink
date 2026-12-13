package com.farmlink.seeker.domain;

import java.time.LocalDateTime;

public class JobOffer {

  private Long id;
  private Long jobPostId;
  private Long seekerPostId;
  private Long posterId;
  private Long workerId;
  private OfferStatus status;
  private String message;
  private LocalDateTime offeredAt;

  public JobOffer() {}

  public static JobOffer offer(
      Long jobPostId,
      Long seekerPostId,
      Long posterId,
      Long workerId,
      String message,
      LocalDateTime now) {
    JobOffer offer = new JobOffer();
    offer.jobPostId = jobPostId;
    offer.seekerPostId = seekerPostId;
    offer.posterId = posterId;
    offer.workerId = workerId;
    offer.status = OfferStatus.OFFERED;
    offer.message = message;
    offer.offeredAt = now;
    return offer;
  }

  public Long getId() {
    return id;
  }

  public Long getJobPostId() {
    return jobPostId;
  }

  public Long getSeekerPostId() {
    return seekerPostId;
  }

  public Long getPosterId() {
    return posterId;
  }

  public Long getWorkerId() {
    return workerId;
  }

  public OfferStatus getStatus() {
    return status;
  }

  public String getMessage() {
    return message;
  }

  public LocalDateTime getOfferedAt() {
    return offeredAt;
  }
}
