package com.farmlink.job.domain;

public enum Precipitation {
  NONE,
  RAIN,
  RAIN_SNOW,
  SNOW,
  SHOWER;

  public static Precipitation fromPty(Integer pty) {
    if (pty == null || pty == 0) {
      return NONE;
    }
    return switch (pty) {
      case 1 -> RAIN;
      case 2 -> RAIN_SNOW;
      case 3 -> SNOW;
      case 4 -> SHOWER;
      default -> NONE;
    };
  }
}
