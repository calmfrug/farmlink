package com.farmlink.application.dto;

import com.farmlink.common.validation.NotBlankIfPresent;
import jakarta.validation.constraints.Size;

public record ApplicationRejectRequest(
    @NotBlankIfPresent(message = "필수 항목이에요. 값을 입력하거나 골라 주세요.")
        @Size(min = 2, max = 500, message = "사유는 2~500자로 입력해 주세요.")
        String reason) {}
