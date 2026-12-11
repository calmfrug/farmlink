package com.farmlink.batch.domain;

import java.time.LocalDate;
import java.time.LocalDateTime;
import org.springframework.batch.core.BatchStatus;

public record BatchExecutionRow(
    Long id,
    LocalDate targetDate,
    BatchStatus status,
    LocalDateTime createTime,
    LocalDateTime endTime) {}
