package com.farmlink.report.dto;

import com.farmlink.report.domain.ReportStatus;
import java.time.LocalDate;

@ReportPeriod
public record ReportSearchRequest(
    ReportStatus status, String reasonType, LocalDate from, LocalDate to) {

  public ReportSearchRequest {
    reasonType = reasonType == null || reasonType.isBlank() ? null : reasonType.strip();
  }
}
