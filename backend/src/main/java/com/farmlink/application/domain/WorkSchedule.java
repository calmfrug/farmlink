package com.farmlink.application.domain;

import java.time.LocalDate;
import java.time.LocalDateTime;

public record WorkSchedule(
    Long id,
    Long applicationId,
    Long workerId,
    LocalDate workDate,
    Attendance attendance,
    LocalDateTime checkedAt,
    CheckedBy checkedBy) {}
