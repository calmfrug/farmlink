package com.farmlink.member.domain;

import java.time.LocalDateTime;

public record MemberHistoryRow(
    Long id,
    Long adminId,
    String adminName,
    MemberHistoryAction action,
    String changes,
    String reason,
    LocalDateTime createdAt) {}
