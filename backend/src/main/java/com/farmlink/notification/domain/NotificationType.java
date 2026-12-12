package com.farmlink.notification.domain;

public enum NotificationType {
  APPLICATION_RECEIVED(""),
  APPLICATION_ACCEPTED(""),
  APPLICATION_REJECTED(""),
  APPLICATION_CANCELED_BY_WORKER(""),
  APPLICATION_CANCELED_BY_POSTER(""),
  JOB_CANCELED(""),
  JOB_APPROVED(""),
  JOB_REJECTED(""),
  QUESTION_RECEIVED(""),
  QUESTION_ANSWERED(""),
  SETTLEMENT_PAID(""),
  ATTENDANCE_NO_SHOW(""),
  ATTENDANCE_DISPUTED(""),
  DISPUTE_RESULT_TO_POSTER(""),
  DISPUTE_RESULT_TO_WORKER(""),
  AUTO_ATTENDANCE_SOON("");

  private final String template;

  NotificationType(String template) {
    this.template = template;
  }

  public String message(String jobTitle) {
    return template.replace("{title}", jobTitle);
  }
}
