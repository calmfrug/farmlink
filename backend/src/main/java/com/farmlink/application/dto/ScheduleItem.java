package com.farmlink.application.dto;

import com.farmlink.application.domain.Attendance;
import com.farmlink.application.domain.CheckedBy;
import com.farmlink.application.domain.CheckinType;
import java.time.LocalDate;
import java.time.OffsetDateTime;

public record ScheduleItem(
    Long id,
    Long applicationId,
    LocalDate workDate,
    Attendance attendance,
    OffsetDateTime checkedAt,
    CheckedBy checkedBy,
    OffsetDateTime noShowFrom,
    OffsetDateTime checkinAt,
    CheckinType checkinType,
    String checkinCode,
    boolean checkinAvailable,
    boolean codeInputAvailable) {}
