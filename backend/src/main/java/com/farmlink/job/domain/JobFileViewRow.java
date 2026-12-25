package com.farmlink.job.domain;

import com.farmlink.member.domain.MemberStatus;
import java.time.LocalDateTime;

public record JobFileViewRow(
    Long id,
    String storedName,
    String contentType,
    Long jobPostId,
    Long posterId,
    JobStatus jobStatus,
    MemberStatus posterStatus,
    LocalDateTime blindedAt) {}
