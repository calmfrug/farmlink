package com.farmlink.settlement.dto;

import com.farmlink.settlement.domain.SettlementStatus;
import java.time.OffsetDateTime;

public record SettlementItem(
    Long id,
    Long applicationId,
    String jobTitle,
    SettlementParty poster,
    SettlementParty worker,
    int dailyWage,
    int workDays,
    int amount,
    SettlementStatus status,
    OffsetDateTime paidAt,
    OffsetDateTime createdAt) {}
