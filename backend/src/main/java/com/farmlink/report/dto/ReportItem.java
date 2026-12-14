package com.farmlink.report.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import com.farmlink.report.domain.ReportStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.OffsetDateTime;

public record ReportItem(
    @Schema(requiredMode = REQUIRED) Long id,
    @Schema(requiredMode = REQUIRED) ReportTarget target,
    @Schema(requiredMode = REQUIRED) String reasonType,
    @Schema(requiredMode = REQUIRED) String reasonName,
    @Schema(requiredMode = REQUIRED) String content,
    @Schema(nullable = true) Long jobPostId,
    @Schema(nullable = true) String jobTitle,
    @Schema(nullable = true) Long applicationId,
    @Schema(nullable = true) Long seekerPostId,
    @Schema(nullable = true) String seekerPostTitle,
    @Schema(requiredMode = REQUIRED) ReportStatus status,
    @Schema(nullable = true) String adminComment,
    @Schema(requiredMode = REQUIRED) OffsetDateTime createdAt,
    @Schema(nullable = true) OffsetDateTime processedAt) {}
