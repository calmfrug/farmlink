package com.farmlink.report.domain;

import com.farmlink.application.domain.ApplicationStatus;
import java.time.LocalDateTime;

public record ReportDealingRow(
    Long applicationId,
    Long jobPostId,
    String jobTitle,
    ReporterRole reporterRole,
    ApplicationStatus status,
    LocalDateTime appliedAt,
    Long noShowDays) {}
