package com.farmlink.application.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import com.farmlink.application.domain.Attendance;
import com.farmlink.application.domain.CheckedBy;
import com.farmlink.application.domain.CheckinType;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.time.OffsetDateTime;

public record ScheduleItem(
    @Schema(requiredMode = REQUIRED) Long id,
    @Schema(requiredMode = REQUIRED) Long applicationId,
    @Schema(requiredMode = REQUIRED) LocalDate workDate,
    @Schema(requiredMode = REQUIRED) Attendance attendance,
    @Schema(nullable = true) OffsetDateTime checkedAt,
    @Schema(nullable = true) CheckedBy checkedBy,
    @Schema(requiredMode = REQUIRED) OffsetDateTime noShowFrom,
    @Schema(nullable = true) OffsetDateTime checkinAt,
    @Schema(nullable = true) CheckinType checkinType,
    @Schema(nullable = true) String checkinCode,
    @Schema(requiredMode = REQUIRED) boolean checkinAvailable,
    @Schema(requiredMode = REQUIRED) boolean codeInputAvailable,
    @Schema(requiredMode = REQUIRED) boolean disputable,
    @Schema(nullable = true) ScheduleDispute dispute) {}
