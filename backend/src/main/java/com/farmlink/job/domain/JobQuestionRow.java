package com.farmlink.job.domain;

import com.farmlink.member.domain.MemberStatus;
import java.time.LocalDateTime;

public record JobQuestionRow(
    Long id,
    Long jobPostId,
    Long askerId,
    String askerName,
    MemberStatus askerStatus,
    String content,
    String answer,
    LocalDateTime answeredAt,
    LocalDateTime createdAt) {}
