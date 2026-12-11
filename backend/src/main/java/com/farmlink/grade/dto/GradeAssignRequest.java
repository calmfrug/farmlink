package com.farmlink.grade.dto;

import static com.farmlink.member.dto.MemberInputRules.REQUIRED;

import com.farmlink.member.dto.MemberInputRules;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

public record GradeAssignRequest(
    @NotBlank(message = REQUIRED) String gradeCode,
    @NotBlank(message = REQUIRED)
        @Size(
            min = MemberInputRules.REASON_MIN,
            max = MemberInputRules.REASON_MAX,
            message = MemberInputRules.REASON_MESSAGE)
        String reason,
    @NotNull(message = REQUIRED) LocalDate lockedUntil) {}
