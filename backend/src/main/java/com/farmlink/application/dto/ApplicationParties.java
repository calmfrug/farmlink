package com.farmlink.application.dto;

import com.farmlink.application.domain.ApplicationStatus;
import java.time.LocalDateTime;

public record ApplicationParties(
    Long applicationId,
    Long posterId,
    Long workerId,
    Long jobPostId,
    ApplicationStatus status,
    LocalDateTime finishedAt) {}
