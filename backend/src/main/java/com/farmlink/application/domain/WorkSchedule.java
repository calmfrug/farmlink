package com.farmlink.application.domain;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

public record WorkSchedule(
    Long id,
    Long applicationId,
    Long workerId,
    LocalDate workDate,
    Attendance attendance,
    LocalDateTime checkedAt,
    CheckedBy checkedBy,
    LocalTime startTime,
    LocalDateTime checkinAt,
    CheckinType checkinType,
    String checkinCode,
    int checkinFailCount) {}
