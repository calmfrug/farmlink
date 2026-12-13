package com.farmlink.application.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import com.farmlink.application.domain.CheckinType;
import com.farmlink.application.domain.DisputeStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.List;

public record AttendanceDisputeAdminDetail(
    @Schema(requiredMode = REQUIRED) Long id,
    @Schema(requiredMode = REQUIRED) Long scheduleId,
    @Schema(requiredMode = REQUIRED) Long applicationId,
    @Schema(requiredMode = REQUIRED) LocalDate workDate,
    @Schema(requiredMode = REQUIRED) DisputeJobRef job,
    @Schema(requiredMode = REQUIRED) DisputeMemberRef poster,
    @Schema(requiredMode = REQUIRED) DisputeMemberRef worker,
    @Schema(requiredMode = REQUIRED) DisputeStatus status,
    @Schema(requiredMode = REQUIRED) OffsetDateTime createdAt,
    @Schema(nullable = true) OffsetDateTime processedAt,
    @Schema(requiredMode = REQUIRED) String reason,
    @Schema(requiredMode = REQUIRED) LocalTime startTime,
    @Schema(requiredMode = REQUIRED) OffsetDateTime checkinAt,
    @Schema(requiredMode = REQUIRED) CheckinType checkinType,
    @Schema(requiredMode = REQUIRED) OffsetDateTime noShowAt,
    @Schema(requiredMode = REQUIRED) List<ScheduleItem> schedules,
    @Schema(nullable = true) DisputeMemberRef admin,
    @Schema(nullable = true) String adminComment) {}
