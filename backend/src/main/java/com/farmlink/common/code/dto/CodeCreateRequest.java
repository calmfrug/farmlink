package com.farmlink.common.code.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CodeCreateRequest(
    @NotBlank(message = CodeInputRules.REQUIRED)
        @Pattern(regexp = CodeInputRules.CODE_REGEX, message = CodeInputRules.CODE_MESSAGE)
        String code,
    @NotBlank(message = CodeInputRules.REQUIRED)
        @Size(
            min = CodeInputRules.CODE_NAME_MIN,
            max = CodeInputRules.CODE_NAME_MAX,
            message = CodeInputRules.CODE_NAME_MESSAGE)
        String codeName,
    @NotNull(message = CodeInputRules.REQUIRED)
        @Min(value = 0, message = CodeInputRules.SORT_ORDER_MESSAGE)
        Integer sortOrder) {}
