package com.farmlink.report.domain;

import java.time.LocalDateTime;

public class Report {

  private Long id;
  private Long reporterId;
  private Long targetId;
  private Long jobPostId;
  private Long applicationId;
  private Long seekerPostId;
  private String reasonType;
  private String content;
  private LocalDateTime createdAt;

  public Report() {}

  public static Report receive(
      Long reporterId,
      Long targetId,
      Long jobPostId,
      Long applicationId,
      Long seekerPostId,
      String reasonType,
      String content,
      LocalDateTime now) {
    Report report = new Report();
    report.reporterId = reporterId;
    report.targetId = targetId;
    report.jobPostId = jobPostId;
    report.applicationId = applicationId;
    report.seekerPostId = seekerPostId;
    report.reasonType = reasonType;
    report.content = content;
    report.createdAt = now;
    return report;
  }

  public Long getId() {
    return id;
  }

  public Long getReporterId() {
    return reporterId;
  }

  public Long getTargetId() {
    return targetId;
  }

  public Long getJobPostId() {
    return jobPostId;
  }

  public Long getApplicationId() {
    return applicationId;
  }

  public Long getSeekerPostId() {
    return seekerPostId;
  }

  public String getReasonType() {
    return reasonType;
  }

  public String getContent() {
    return content;
  }

  public LocalDateTime getCreatedAt() {
    return createdAt;
  }
}
