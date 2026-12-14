package com.farmlink.application.domain;

import java.time.LocalDate;

public final class ApplicationPolicy {

  public static final int RESPONSE_DEADLINE_DAYS = 3;

  private ApplicationPolicy() {}

  public static LocalDate responseDeadline(LocalDate appliedDate, LocalDate firstWorkDate) {
    LocalDate deadline = appliedDate.plusDays(RESPONSE_DEADLINE_DAYS);
    return deadline.isBefore(firstWorkDate) ? deadline : firstWorkDate;
  }
}
