package com.farmlink.report.dto;

import static com.farmlink.report.dto.ReportInputRules.REQUIRED;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ProcessRequest(
    @NotBlank(message = REQUIRED)
        @Size(
            min = ReportInputRules.COMMENT_MIN,
            max = ReportInputRules.COMMENT_MAX,
            message = ReportInputRules.COMMENT_MESSAGE)
        String comment) {}
