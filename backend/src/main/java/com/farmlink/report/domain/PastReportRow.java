package com.farmlink.report.domain;

import java.time.LocalDateTime;

public record PastReportRow(
    Long id,
    ReportDirection direction,
    String reasonType,
    String reasonName,
    ReportStatus status,
    LocalDateTime createdAt) {}
