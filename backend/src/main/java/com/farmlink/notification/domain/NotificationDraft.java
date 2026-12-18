package com.farmlink.notification.domain;

public record NotificationDraft(
    Long memberId, Long jobPostId, Long applicationId, String jobTitle, String dedupeKey) {}
