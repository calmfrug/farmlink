package com.farmlink.application.dto;

import jakarta.validation.constraints.Pattern;

public record CheckInRequest(
    @Pattern(regexp = "[0-9]{6}", message = "현장 확인 코드는 숫자 6자리로 입력해 주세요.") String code) {}
