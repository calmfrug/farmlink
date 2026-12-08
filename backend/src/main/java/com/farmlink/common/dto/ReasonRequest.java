package com.farmlink.common.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 관리자 처리 API가 함께 쓰는 처리 사유 (PRD 6절 "처리 사유": 2~500자, 공백만 있는 값은 필수 문구). */
public record ReasonRequest(
    @NotBlank(message = "필수 항목입니다. 값을 입력하거나 고르세요.")
        @Size(min = 2, max = 500, message = "사유는 2~500자로 입력하세요.")
        String reason) {}
