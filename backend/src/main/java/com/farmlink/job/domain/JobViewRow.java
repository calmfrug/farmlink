package com.farmlink.job.domain;

import com.farmlink.member.domain.MemberStatus;
import java.time.LocalDate;
import java.time.LocalDateTime;

public record JobViewRow(
    Long id,
    Long posterId,
    JobStatus status,
    LocalDate firstWorkDate,
    LocalDate lastWorkDate,
    MemberStatus posterStatus,
    LocalDateTime blindedAt) {}
