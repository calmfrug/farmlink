package com.farmlink.seeker.dto;

import static com.farmlink.job.dto.JobInputRules.REQUIRED;

import jakarta.validation.constraints.NotNull;

public record FavoriteWorkerAddRequest(@NotNull(message = REQUIRED) Long workerId) {}
