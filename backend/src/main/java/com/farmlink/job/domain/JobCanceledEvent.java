package com.farmlink.job.domain;

import java.time.LocalDate;

public record JobCanceledEvent(Long jobPostId, LocalDate today, String reason) {}
