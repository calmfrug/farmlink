package com.farmlink.batch.dto;

import static com.farmlink.member.dto.MemberInputRules.REQUIRED;

import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;

public record BatchRunRequest(@NotNull(message = REQUIRED) LocalDate targetDate) {}
