package com.farmlink.job.domain;

public enum JobSort {
  latest("j.created_at DESC, j.id DESC"),
  wageDesc("j.daily_wage DESC, j.id DESC"),
  workDateAsc("j.first_work_date ASC, j.id ASC"),
  distanceAsc("distance_m ASC, j.id DESC");

  private final String orderBy;

  JobSort(String orderBy) {
    this.orderBy = orderBy;
  }

  public String orderBy() {
    return orderBy;
  }
}
