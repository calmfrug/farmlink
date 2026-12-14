package com.farmlink.application.domain;

public enum ApplicantSort {
  appliedAt("a.applied_at ASC, a.id ASC"),
  reliability(
      "applicant_no_show_count90d ASC, applicant_completed_count DESC, a.applied_at ASC, a.id ASC");

  private final String orderBy;

  ApplicantSort(String orderBy) {
    this.orderBy = orderBy;
  }

  public String orderBy() {
    return orderBy;
  }
}
