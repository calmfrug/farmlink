package com.farmlink.report.domain;

import com.farmlink.member.domain.MemberStatus;
import java.time.LocalDateTime;

public record ReportRow(
    Long id,
    Long targetId,
    String targetName,
    MemberStatus targetStatus,
    String reasonType,
    String content,
    Long jobPostId,
    String jobTitle,
    Long applicationId,
    ReportStatus status,
    String adminComment,
    LocalDateTime createdAt,
    LocalDateTime processedAt) {}
