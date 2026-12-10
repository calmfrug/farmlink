package com.farmlink.report.dto;

import com.farmlink.report.domain.ReportStatus;
import java.time.OffsetDateTime;

public record ReportItem(
    Long id,
    ReportTarget target,
    String reasonType,
    String reasonName,
    String content,
    Long jobPostId,
    String jobTitle,
    Long applicationId,
    ReportStatus status,
    String adminComment,
    OffsetDateTime createdAt,
    OffsetDateTime processedAt) {}
