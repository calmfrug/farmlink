package com.farmlink.common.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** 관리자 처리 API가 함께 쓰는 처리 사유 (PRD 6절 "처리 사유": 2~500자). */
public record ReasonRequest(
    @NotNull(message = "필수 항목입니다. 값을 입력하거나 고르세요.")
        @Size(min = 2, max = 500, message = "2자 이상 500자 이하로 입력하세요.")
        String reason) {}
