package com.farmlink.report.dto;

import com.farmlink.report.domain.ReportDirection;
import com.farmlink.report.domain.ReportStatus;
import java.time.OffsetDateTime;

public record PastReport(
    Long id,
    ReportDirection direction,
    String reasonType,
    String reasonName,
    ReportStatus status,
    OffsetDateTime createdAt) {}
