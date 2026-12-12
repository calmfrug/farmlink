package com.farmlink.report.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import com.farmlink.application.domain.ApplicationStatus;
import com.farmlink.report.domain.ReporterRole;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.OffsetDateTime;

public record ReportDealing(
    @Schema(requiredMode = REQUIRED) Long applicationId,
    @Schema(requiredMode = REQUIRED) Long jobPostId,
    @Schema(requiredMode = REQUIRED) String jobTitle,
    @Schema(requiredMode = REQUIRED) ReporterRole reporterRole,
    @Schema(requiredMode = REQUIRED) ApplicationStatus status,
    @Schema(requiredMode = REQUIRED) OffsetDateTime appliedAt,
    @Schema(requiredMode = REQUIRED) int noShowDays) {}
