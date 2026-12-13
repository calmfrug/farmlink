package com.farmlink.application.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record DisputeResolveRequest(
    @NotBlank(message = "필수 항목이에요. 값을 입력하거나 골라 주세요.")
        @Size(min = 2, max = 500, message = "사유는 2~500자로 입력해 주세요.")
        String comment) {}
