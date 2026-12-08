package com.farmlink.member.dto;

import com.farmlink.member.domain.MemberHistoryAction;
import java.time.OffsetDateTime;
import java.util.Map;

public record MemberHistoryItem(
    Long id,
    Long adminId,
    String adminName,
    MemberHistoryAction action,
    Map<String, Object> changes,
    String reason,
    OffsetDateTime createdAt) {}
