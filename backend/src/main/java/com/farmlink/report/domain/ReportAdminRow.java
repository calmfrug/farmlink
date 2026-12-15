package com.farmlink.report.domain;

import com.farmlink.member.domain.MemberStatus;
import java.time.LocalDate;
import java.time.LocalDateTime;

public record ReportAdminRow(
    Long id,
    Long reporterId,
    String reporterName,
    MemberStatus reporterStatus,
    String reporterGradeCode,
    Long targetId,
    String targetName,
    MemberStatus targetStatus,
    String targetGradeCode,
    String reasonType,
    String content,
    Long jobPostId,
    String jobTitle,
    Long applicationId,
    Long seekerPostId,
    String seekerPostTitle,
    String postStatus,
    String postHiddenReason,
    LocalDate postLastWorkDate,
    LocalDateTime postBlindedAt,
    Boolean postOwnedByTarget,
    ReportStatus status,
    String adminComment,
    Long adminId,
    String adminName,
    Long blockId,
    LocalDateTime createdAt,
    LocalDateTime processedAt) {}
