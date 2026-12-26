package com.farmlink.job.dto;

import java.time.LocalDate;
import java.util.Map;

public record PendingApplications(
    int count, LocalDate nextResponseDeadline, Map<LocalDate, Integer> countByDate) {

  public static final PendingApplications NONE = new PendingApplications(0, null, Map.of());
}
