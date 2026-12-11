package com.farmlink.batch;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.batch.domain.BatchExecutionStatus;
import java.util.EnumMap;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;

class BatchExecutionStatusTest {

  @Test
  @DisplayName(
      "[BAT-01] Spring Batch 상태 STARTING, STARTED, COMPLETED, FAILED, STOPPING, STOPPED, ABANDONED, UNKNOWN은 각각 STARTED, STARTED, COMPLETED, FAILED, FAILED, FAILED, FAILED, FAILED가 된다")
  void convertsEveryBatchStatus() {
    Map<BatchStatus, BatchExecutionStatus> converted = new EnumMap<>(BatchStatus.class);
    for (BatchStatus status : BatchStatus.values()) {
      converted.put(status, BatchExecutionStatus.from(status));
    }

    assertThat(converted)
        .containsOnly(
            Map.entry(BatchStatus.STARTING, BatchExecutionStatus.STARTED),
            Map.entry(BatchStatus.STARTED, BatchExecutionStatus.STARTED),
            Map.entry(BatchStatus.COMPLETED, BatchExecutionStatus.COMPLETED),
            Map.entry(BatchStatus.FAILED, BatchExecutionStatus.FAILED),
            Map.entry(BatchStatus.STOPPING, BatchExecutionStatus.FAILED),
            Map.entry(BatchStatus.STOPPED, BatchExecutionStatus.FAILED),
            Map.entry(BatchStatus.ABANDONED, BatchExecutionStatus.FAILED),
            Map.entry(BatchStatus.UNKNOWN, BatchExecutionStatus.FAILED));
  }
}
