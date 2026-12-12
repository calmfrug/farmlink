package com.farmlink.report.dto;

import com.farmlink.common.validation.DatePeriod;
import com.farmlink.common.validation.ValidPeriod;
import com.farmlink.report.domain.ReportStatus;
import java.time.LocalDate;

@ValidPeriod
public record ReportSearchRequest(
    ReportStatus status, String reasonType, LocalDate from, LocalDate to) implements DatePeriod {

  public ReportSearchRequest {
    reasonType = reasonType == null || reasonType.isBlank() ? null : reasonType.strip();
  }
}
