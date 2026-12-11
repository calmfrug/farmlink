package com.farmlink.report.dto;

import com.farmlink.report.domain.ReportStatus;
import java.time.LocalDate;

public record ReportSearchRequest(
    ReportStatus status, String reasonType, LocalDate from, LocalDate to) {}
