package com.farmlink.application.dto;

import com.farmlink.application.domain.ApplicationStatus;

public record FinishResult(ApplicationStatus status, Long settlementId) {}
