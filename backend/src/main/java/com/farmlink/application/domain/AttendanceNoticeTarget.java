package com.farmlink.application.domain;

public record AttendanceNoticeTarget(
    Long applicationId, Long jobPostId, Long posterId, String jobTitle) {}
