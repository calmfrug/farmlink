package com.farmlink.application.dto;

import com.farmlink.application.domain.ApplicationStatus;

public record AttendanceResult(
    ScheduleItem schedule, ApplicationStatus applicationStatus, Long settlementId) {}
