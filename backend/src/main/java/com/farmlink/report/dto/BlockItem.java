package com.farmlink.report.dto;

import java.time.OffsetDateTime;

public record BlockItem(
    Long id,
    BlockMember memberA,
    BlockMember memberB,
    Long reportId,
    String reason,
    BlockMember blockedBy,
    OffsetDateTime createdAt,
    boolean active,
    OffsetDateTime releasedAt,
    BlockMember releasedBy,
    String releaseReason) {}
