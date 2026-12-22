package com.farmlink.job.domain;

public enum JobSort {
  latest("j.created_at DESC, j.id DESC", "j.created_at", "<"),
  wageDesc("j.daily_wage DESC, j.id DESC", "j.daily_wage", "<"),
  workDateAsc("j.first_work_date ASC, j.id ASC", "j.first_work_date", ">"),
  distanceAsc("distance_m ASC, j.id DESC", null, null);

  private final String orderBy;
  private final String cursorColumn;
  private final String cursorComparison;

  JobSort(String orderBy, String cursorColumn, String cursorComparison) {
    this.orderBy = orderBy;
    this.cursorColumn = cursorColumn;
    this.cursorComparison = cursorComparison;
  }

  public String orderBy() {
    return orderBy;
  }

  public String cursorColumn() {
    return cursorColumn;
  }

  public String cursorComparison() {
    return cursorComparison;
  }
}
