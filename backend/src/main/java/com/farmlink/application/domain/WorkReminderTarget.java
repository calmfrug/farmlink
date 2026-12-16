package com.farmlink.application.domain;

public record WorkReminderTarget(
    Long applicationId, Long workerId, Long jobPostId, String jobTitle) {}
