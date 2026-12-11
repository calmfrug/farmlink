package com.farmlink.batch.dto;

import com.farmlink.batch.domain.BatchExecutionStatus;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

public record BatchExecutionItem(
    Long id,
    LocalDate targetDate,
    BatchExecutionStatus status,
    OffsetDateTime startedAt,
    OffsetDateTime endedAt,
    List<BatchStepItem> steps) {}
