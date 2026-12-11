package com.farmlink.report.domain;

import java.time.LocalDateTime;

public record BlockRow(
    Long id,
    Long memberLowId,
    String memberLowName,
    Long memberHighId,
    String memberHighName,
    Long reportId,
    String reason,
    Long blockedById,
    String blockedByName,
    LocalDateTime createdAt,
    LocalDateTime releasedAt,
    Long releasedById,
    String releasedByName,
    String releaseReason) {}
