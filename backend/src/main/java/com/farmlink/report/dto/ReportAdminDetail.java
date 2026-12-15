package com.farmlink.report.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import com.farmlink.report.domain.ReportStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

public record ReportAdminDetail(
    @Schema(requiredMode = REQUIRED) Long id,
    @Schema(requiredMode = REQUIRED) ReportPartySummary reporter,
    @Schema(requiredMode = REQUIRED) ReportPartySummary target,
    @Schema(requiredMode = REQUIRED) String reasonType,
    @Schema(requiredMode = REQUIRED) String reasonName,
    @Schema(requiredMode = REQUIRED) String content,
    @Schema(nullable = true) Long jobPostId,
    @Schema(nullable = true) String jobTitle,
    @Schema(nullable = true) Long applicationId,
    @Schema(nullable = true) Long seekerPostId,
    @Schema(nullable = true) String seekerPostTitle,
    @Schema(nullable = true) String postStatus,
    @Schema(nullable = true) String postHiddenReason,
    @Schema(nullable = true) LocalDate postLastWorkDate,
    @Schema(nullable = true) OffsetDateTime postBlindedAt,
    @Schema(nullable = true) Boolean postOwnedByTarget,
    @Schema(requiredMode = REQUIRED) ReportStatus status,
    @Schema(nullable = true) String adminComment,
    @Schema(nullable = true) ReportAdminSummary admin,
    @Schema(nullable = true) Long blockId,
    @Schema(requiredMode = REQUIRED) OffsetDateTime createdAt,
    @Schema(nullable = true) OffsetDateTime processedAt,
    @Schema(requiredMode = REQUIRED) List<ReportDealing> dealings,
    @Schema(requiredMode = REQUIRED) List<PastReport> pastReports) {}
