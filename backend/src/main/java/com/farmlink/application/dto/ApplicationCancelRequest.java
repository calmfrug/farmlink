package com.farmlink.application.dto;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record ApplicationCancelRequest(
    @Pattern(regexp = "(?s).*\\S.*", message = "필수 항목입니다. 값을 입력하거나 고르세요.")
        @Size(min = 2, max = 500, message = "사유는 2~500자로 입력하세요.")
        String reason) {}
