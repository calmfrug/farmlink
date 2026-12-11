package com.farmlink.batch.dto;

import com.farmlink.batch.domain.BatchExecutionStatus;
import com.farmlink.batch.domain.DailyStep;

public record BatchStepItem(
    DailyStep name, BatchExecutionStatus status, long readCount, long writeCount) {}
