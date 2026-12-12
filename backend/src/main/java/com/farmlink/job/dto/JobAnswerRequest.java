package com.farmlink.job.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record JobAnswerRequest(
    @NotBlank(message = JobInputRules.REQUIRED)
        @Size(
            min = JobInputRules.QUESTION_MIN,
            max = JobInputRules.QUESTION_MAX,
            message = JobInputRules.ANSWER_MESSAGE)
        String answer) {}
