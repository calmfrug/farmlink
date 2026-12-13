package com.farmlink.application.dto;

import jakarta.validation.constraints.NotNull;

public record AttendanceRequest(
    @NotNull(message = "필수 항목이에요. 값을 입력하거나 골라 주세요.") AttendanceChoice attendance) {}
