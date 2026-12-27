package com.farmlink.report.domain;

import com.farmlink.member.domain.MemberStatus;
import java.time.LocalDateTime;

public record ReportRow(
    Long id,
    Long targetId,
    String targetName,
    MemberStatus targetStatus,
    String reasonType,
    String reasonName,
    String content,
    Long jobPostId,
    String jobTitle,
    Long applicationId,
    Long seekerPostId,
    String seekerPostTitle,
    ReportStatus status,
    String adminComment,
    LocalDateTime createdAt,
    LocalDateTime processedAt) {}
