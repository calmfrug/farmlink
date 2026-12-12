package com.farmlink.report.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import com.farmlink.report.domain.ReportDirection;
import com.farmlink.report.domain.ReportStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.OffsetDateTime;

public record PastReport(
    @Schema(requiredMode = REQUIRED) Long id,
    @Schema(requiredMode = REQUIRED) ReportDirection direction,
    @Schema(requiredMode = REQUIRED) String reasonType,
    @Schema(requiredMode = REQUIRED) String reasonName,
    @Schema(requiredMode = REQUIRED) ReportStatus status,
    @Schema(requiredMode = REQUIRED) OffsetDateTime createdAt) {}
