package com.farmlink.job.dto;

import java.time.OffsetDateTime;

public record JobQuestionItem(
    Long id,
    Long jobPostId,
    JobQuestionAsker asker,
    String content,
    String answer,
    OffsetDateTime answeredAt,
    OffsetDateTime createdAt,
    boolean deletable) {}
