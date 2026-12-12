package com.farmlink.job.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record JobQuestionRequest(
    @NotBlank(message = JobInputRules.REQUIRED)
        @Size(
            min = JobInputRules.QUESTION_MIN,
            max = JobInputRules.QUESTION_MAX,
            message = JobInputRules.QUESTION_MESSAGE)
        String content) {}
