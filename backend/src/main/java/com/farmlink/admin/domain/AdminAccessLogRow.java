package com.farmlink.admin.domain;

import java.time.LocalDateTime;

public record AdminAccessLogRow(
    Long id,
    Long adminId,
    String adminName,
    AccessAction action,
    Long targetMemberId,
    String summary,
    LocalDateTime createdAt) {}
