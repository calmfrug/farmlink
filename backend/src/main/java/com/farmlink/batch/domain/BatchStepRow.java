package com.farmlink.batch.domain;

import org.springframework.batch.core.BatchStatus;

public record BatchStepRow(
    Long jobExecutionId,
    DailyStep name,
    BatchStatus status,
    long readCount,
    long writeCount,
    long skipCount) {}
