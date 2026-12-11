package com.farmlink.report.domain;

import java.time.LocalDateTime;

public record PastReportRow(
    Long id,
    ReportDirection direction,
    String reasonType,
    ReportStatus status,
    LocalDateTime createdAt) {}
