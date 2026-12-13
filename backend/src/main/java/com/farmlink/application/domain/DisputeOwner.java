package com.farmlink.application.domain;

public record DisputeOwner(
    Long scheduleId, Long applicationId, Long jobPostId, Long posterId, Long workerId) {}
