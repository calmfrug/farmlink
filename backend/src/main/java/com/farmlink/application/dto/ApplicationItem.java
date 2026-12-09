package com.farmlink.application.dto;

import com.farmlink.application.domain.ApplicationStatus;
import com.farmlink.application.domain.CanceledBy;
import java.time.OffsetDateTime;

public record ApplicationItem(
    Long id,
    ApplicationStatus status,
    CanceledBy canceledBy,
    OffsetDateTime appliedAt,
    OffsetDateTime decidedAt,
    OffsetDateTime acceptedAt,
    OffsetDateTime canceledAt,
    OffsetDateTime finishedAt,
    String cancelReason,
    String rejectReason,
    ApplicationJobSummary job,
    ApplicationPosterSummary poster,
    ApplicationApplicantSummary applicant,
    boolean reviewable,
    boolean myReviewWritten) {}
