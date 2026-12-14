package com.farmlink.common.limits;

import java.math.BigDecimal;

public final class LocationLimits {

  public static final String LATITUDE_MIN = "33.0";
  public static final String LATITUDE_MAX = "38.7";
  public static final String LONGITUDE_MIN = "124.5";
  public static final String LONGITUDE_MAX = "132.0";
  public static final int SCALE = 6;
  public static final String LATITUDE_MESSAGE = "위도는 33.0~38.7 사이로 입력하세요.";
  public static final String LONGITUDE_MESSAGE = "경도는 124.5~132.0 사이로 입력하세요.";

  private static final BigDecimal LAT_MIN = new BigDecimal(LATITUDE_MIN);
  private static final BigDecimal LAT_MAX = new BigDecimal(LATITUDE_MAX);
  private static final BigDecimal LNG_MIN = new BigDecimal(LONGITUDE_MIN);
  private static final BigDecimal LNG_MAX = new BigDecimal(LONGITUDE_MAX);

  public static boolean latitudeInRange(BigDecimal value) {
    return value.compareTo(LAT_MIN) >= 0 && value.compareTo(LAT_MAX) <= 0;
  }

  public static boolean longitudeInRange(BigDecimal value) {
    return value.compareTo(LNG_MIN) >= 0 && value.compareTo(LNG_MAX) <= 0;
  }

  private LocationLimits() {}
}
