package com.farmlink.report.dto;

import com.farmlink.application.domain.ApplicationStatus;
import com.farmlink.report.domain.ReporterRole;
import java.time.OffsetDateTime;

public record ReportDealing(
    Long applicationId,
    Long jobPostId,
    String jobTitle,
    ReporterRole reporterRole,
    ApplicationStatus status,
    OffsetDateTime appliedAt,
    int noShowDays) {}
