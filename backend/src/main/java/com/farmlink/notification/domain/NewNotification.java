package com.farmlink.notification.domain;

import java.time.LocalDateTime;

public class NewNotification {

  private Long id;
  private Long memberId;
  private NotificationType type;
  private String message;
  private Long jobPostId;
  private Long applicationId;
  private String dedupeKey;
  private LocalDateTime createdAt;

  public NewNotification() {}

  public static NewNotification of(
      Long memberId,
      NotificationType type,
      String message,
      Long jobPostId,
      Long applicationId,
      LocalDateTime createdAt) {
    return of(memberId, type, message, jobPostId, applicationId, null, createdAt);
  }

  public static NewNotification of(
      Long memberId,
      NotificationType type,
      String message,
      Long jobPostId,
      Long applicationId,
      String dedupeKey,
      LocalDateTime createdAt) {
    NewNotification notification = new NewNotification();
    notification.memberId = memberId;
    notification.type = type;
    notification.message = message;
    notification.jobPostId = jobPostId;
    notification.applicationId = applicationId;
    notification.dedupeKey = dedupeKey;
    notification.createdAt = createdAt;
    return notification;
  }

  public Long getId() {
    return id;
  }

  public Long getMemberId() {
    return memberId;
  }

  public NotificationType getType() {
    return type;
  }

  public String getMessage() {
    return message;
  }

  public Long getJobPostId() {
    return jobPostId;
  }

  public Long getApplicationId() {
    return applicationId;
  }

  public String getDedupeKey() {
    return dedupeKey;
  }

  public LocalDateTime getCreatedAt() {
    return createdAt;
  }
}
