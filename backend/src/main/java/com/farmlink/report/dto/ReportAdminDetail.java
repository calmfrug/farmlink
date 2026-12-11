package com.farmlink.report.dto;

import com.farmlink.report.domain.ReportStatus;
import java.time.OffsetDateTime;
import java.util.List;

public record ReportAdminDetail(
    Long id,
    ReportPartySummary reporter,
    ReportPartySummary target,
    String reasonType,
    String reasonName,
    String content,
    Long jobPostId,
    String jobTitle,
    Long applicationId,
    ReportStatus status,
    String adminComment,
    ReportAdminSummary admin,
    Long blockId,
    OffsetDateTime createdAt,
    OffsetDateTime processedAt,
    List<ReportDealing> dealings,
    List<PastReport> pastReports) {}
