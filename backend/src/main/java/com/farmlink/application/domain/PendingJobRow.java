package com.farmlink.application.domain;

import java.time.LocalDate;
import java.time.LocalDateTime;

public record PendingJobRow(
    Long jobPostId, int count, LocalDateTime firstAppliedAt, LocalDate firstWorkDate) {}
