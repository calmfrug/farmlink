package com.farmlink.application.dto;

import jakarta.validation.constraints.NotNull;

public record AttendanceRequest(
    @NotNull(message = "필수 항목입니다. 값을 입력하거나 고르세요.") AttendanceChoice attendance) {}
