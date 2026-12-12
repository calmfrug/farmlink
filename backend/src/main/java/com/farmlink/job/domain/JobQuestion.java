package com.farmlink.job.domain;

import java.time.LocalDateTime;

public class JobQuestion {

  private Long id;
  private Long jobPostId;
  private Long askerId;
  private String content;
  private LocalDateTime createdAt;

  public JobQuestion() {}

  public static JobQuestion ask(
      Long jobPostId, Long askerId, String content, LocalDateTime createdAt) {
    JobQuestion question = new JobQuestion();
    question.jobPostId = jobPostId;
    question.askerId = askerId;
    question.content = content;
    question.createdAt = createdAt;
    return question;
  }

  public Long getId() {
    return id;
  }

  public Long getJobPostId() {
    return jobPostId;
  }

  public Long getAskerId() {
    return askerId;
  }

  public String getContent() {
    return content;
  }

  public LocalDateTime getCreatedAt() {
    return createdAt;
  }
}
