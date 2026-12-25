package com.farmlink.job.domain;

import java.time.LocalDateTime;

public record JobCanceledEvent(
    Long jobPostId, LocalDateTime canceledAt, String reason, boolean hidden) {}
