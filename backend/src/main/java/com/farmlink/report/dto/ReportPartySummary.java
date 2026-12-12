package com.farmlink.report.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import com.farmlink.member.domain.MemberStatus;
import io.swagger.v3.oas.annotations.media.Schema;

public record ReportPartySummary(
    @Schema(requiredMode = REQUIRED) Long id,
    @Schema(requiredMode = REQUIRED) String name,
    @Schema(requiredMode = REQUIRED) MemberStatus status,
    @Schema(nullable = true) String gradeCode) {}
