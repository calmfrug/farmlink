package com.farmlink.application.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import com.farmlink.application.domain.ApplicationStatus;
import com.farmlink.application.domain.CanceledBy;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

public record ApplicationItem(
    @Schema(requiredMode = REQUIRED) Long id,
    @Schema(requiredMode = REQUIRED) ApplicationStatus status,
    @Schema(nullable = true) CanceledBy canceledBy,
    @Schema(requiredMode = REQUIRED) OffsetDateTime appliedAt,
    @Schema(nullable = true) LocalDate responseDeadline,
    @Schema(nullable = true) OffsetDateTime decidedAt,
    @Schema(nullable = true) OffsetDateTime acceptedAt,
    @Schema(nullable = true) OffsetDateTime canceledAt,
    @Schema(nullable = true) OffsetDateTime finishedAt,
    @Schema(nullable = true) String cancelReason,
    @Schema(nullable = true) String rejectReason,
    @Schema(requiredMode = REQUIRED) List<LocalDate> workDates,
    @Schema(requiredMode = REQUIRED) ApplicationJobSummary job,
    @Schema(nullable = true) ScheduleItem todaySchedule,
    @Schema(nullable = true) String workAddress,
    @Schema(nullable = true) ApplicationPosterSummary poster,
    @Schema(nullable = true) ApplicationApplicantSummary applicant,
    @Schema(requiredMode = REQUIRED) boolean reviewable,
    @Schema(requiredMode = REQUIRED) boolean myReviewWritten) {}
