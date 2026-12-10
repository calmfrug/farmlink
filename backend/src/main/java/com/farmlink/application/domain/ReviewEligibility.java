package com.farmlink.application.domain;

import java.time.LocalDate;
import java.time.LocalDateTime;

public final class ReviewEligibility {

  public static final int WINDOW_DAYS = 14;

  private ReviewEligibility() {}

  public static boolean isReviewable(ApplicationStatus status) {
    return status == ApplicationStatus.COMPLETED || status == ApplicationStatus.NO_SHOW;
  }

  public static boolean mayReview(ApplicationStatus status, boolean reviewerIsPoster) {
    return status == ApplicationStatus.COMPLETED
        || (status == ApplicationStatus.NO_SHOW && reviewerIsPoster);
  }

  public static boolean isWindowOpen(LocalDateTime finishedAt, LocalDate today) {
    return !today.isAfter(finishedAt.toLocalDate().plusDays(WINDOW_DAYS));
  }
}
