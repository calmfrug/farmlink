package com.farmlink.job.domain;

public enum AlertReason {
  RAIN_SNOW("비·눈"),
  WIND("강풍"),
  HEAT("폭염"),
  COLD("한파");

  private final String label;

  AlertReason(String label) {
    this.label = label;
  }

  public String label() {
    return label;
  }
}
