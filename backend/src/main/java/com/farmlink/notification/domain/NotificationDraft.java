package com.farmlink.notification.domain;

import java.util.Map;

public record NotificationDraft(
    Long memberId,
    Long jobPostId,
    Long applicationId,
    String jobTitle,
    Map<String, String> params,
    String dedupeKey) {

  public NotificationDraft(
      Long memberId, Long jobPostId, Long applicationId, String jobTitle, String dedupeKey) {
    this(memberId, jobPostId, applicationId, jobTitle, Map.of(), dedupeKey);
  }
}
