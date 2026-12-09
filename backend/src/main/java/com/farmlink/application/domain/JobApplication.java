package com.farmlink.application.domain;

import java.time.LocalDateTime;

public class JobApplication {

  private Long id;
  private Long jobPostId;
  private Long applicantId;
  private ApplicationStatus status;
  private CanceledBy canceledBy;
  private LocalDateTime appliedAt;
  private LocalDateTime decidedAt;
  private LocalDateTime acceptedAt;
  private LocalDateTime canceledAt;
  private LocalDateTime finishedAt;
  private String cancelReason;
  private String rejectReason;

  public JobApplication() {}

  public static JobApplication apply(Long jobPostId, Long applicantId, LocalDateTime now) {
    JobApplication application = new JobApplication();
    application.jobPostId = jobPostId;
    application.applicantId = applicantId;
    application.status = ApplicationStatus.APPLIED;
    application.appliedAt = now;
    return application;
  }

  public Long getId() {
    return id;
  }

  public Long getJobPostId() {
    return jobPostId;
  }

  public Long getApplicantId() {
    return applicantId;
  }

  public ApplicationStatus getStatus() {
    return status;
  }

  public CanceledBy getCanceledBy() {
    return canceledBy;
  }

  public LocalDateTime getAppliedAt() {
    return appliedAt;
  }

  public LocalDateTime getDecidedAt() {
    return decidedAt;
  }

  public LocalDateTime getAcceptedAt() {
    return acceptedAt;
  }

  public LocalDateTime getCanceledAt() {
    return canceledAt;
  }

  public LocalDateTime getFinishedAt() {
    return finishedAt;
  }

  public String getCancelReason() {
    return cancelReason;
  }

  public String getRejectReason() {
    return rejectReason;
  }
}
