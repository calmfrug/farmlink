package com.farmlink.report.dto;

import static com.farmlink.report.dto.ReportInputRules.REQUIRED;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record ReportCreateRequest(
    @NotNull(message = REQUIRED) Long targetId,
    @NotBlank(message = REQUIRED) String reasonType,
    @NotBlank(message = REQUIRED)
        @Size(
            min = ReportInputRules.CONTENT_MIN,
            max = ReportInputRules.CONTENT_MAX,
            message = ReportInputRules.CONTENT_MESSAGE)
        String content,
    Long jobPostId,
    Long applicationId,
    Long seekerPostId) {}
