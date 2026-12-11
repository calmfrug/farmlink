package com.farmlink.report.dto;

import com.farmlink.member.domain.MemberStatus;

public record ReportPartySummary(Long id, String name, MemberStatus status, String gradeCode) {}
