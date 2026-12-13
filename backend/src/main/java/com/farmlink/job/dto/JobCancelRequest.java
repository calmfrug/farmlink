package com.farmlink.job.dto;

import static com.farmlink.job.dto.JobInputRules.REQUIRED;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record JobCancelRequest(
    @NotBlank(message = REQUIRED) @Size(min = 2, max = 500, message = "사유는 2~500자로 입력해 주세요.")
        String reason) {}
