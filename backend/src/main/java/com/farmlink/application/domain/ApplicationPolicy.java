package com.farmlink.application.domain;

import java.time.LocalDate;

public final class ApplicationPolicy {

  public static final int RESPONSE_DEADLINE_DAYS = 3;
  public static final int APPLICATIONS_PER_JOB_DAY_MAX = 3;

  private ApplicationPolicy() {}

  public static LocalDate responseDeadline(LocalDate appliedDate, LocalDate firstWorkDate) {
    LocalDate deadline = appliedDate.plusDays(RESPONSE_DEADLINE_DAYS);
    return deadline.isBefore(firstWorkDate) ? deadline : firstWorkDate;
  }
}
