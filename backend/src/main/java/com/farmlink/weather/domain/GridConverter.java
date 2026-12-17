package com.farmlink.weather.domain;

import java.time.LocalDateTime;

public final class GridConverter {

  private static final double RE = 6371.00877;
  private static final double GRID = 5.0;
  private static final double SLAT1 = 30.0;
  private static final double SLAT2 = 60.0;
  private static final double OLON = 126.0;
  private static final double OLAT = 38.0;
  private static final double XO = 43.0;
  private static final double YO = 136.0;
  private static final double DEGRAD = Math.PI / 180.0;
  private static final double PI_OVER_FOUR = Math.PI * 0.25;
  private static final int FIRST_BASE_HOUR = 2;
  private static final int BASE_INTERVAL_HOURS = 3;
  private static final int RELEASE_DELAY_MINUTES = 10;

  private static final double RE_GRID = RE / GRID;
  private static final double SLAT1_RAD = SLAT1 * DEGRAD;
  private static final double SLAT2_RAD = SLAT2 * DEGRAD;
  private static final double OLON_RAD = OLON * DEGRAD;
  private static final double OLAT_RAD = OLAT * DEGRAD;
  private static final double SN;
  private static final double SF;
  private static final double RO;

  static {
    double sn = Math.tan(PI_OVER_FOUR + SLAT2_RAD * 0.5) / Math.tan(PI_OVER_FOUR + SLAT1_RAD * 0.5);
    sn = Math.log(Math.cos(SLAT1_RAD) / Math.cos(SLAT2_RAD)) / Math.log(sn);
    double sf = Math.tan(PI_OVER_FOUR + SLAT1_RAD * 0.5);
    sf = Math.pow(sf, sn) * Math.cos(SLAT1_RAD) / sn;
    double ro = Math.tan(PI_OVER_FOUR + OLAT_RAD * 0.5);
    ro = RE_GRID * sf / Math.pow(ro, sn);
    SN = sn;
    SF = sf;
    RO = ro;
  }

  private GridConverter() {}

  public static Grid toGrid(double latitude, double longitude) {
    double ra = Math.tan(PI_OVER_FOUR + latitude * DEGRAD * 0.5);
    ra = RE_GRID * SF / Math.pow(ra, SN);
    double theta = longitude * DEGRAD - OLON_RAD;
    if (theta > Math.PI) {
      theta -= 2.0 * Math.PI;
    }
    if (theta < -Math.PI) {
      theta += 2.0 * Math.PI;
    }
    theta *= SN;
    int nx = (int) (ra * Math.sin(theta) + XO + 0.5);
    int ny = (int) (RO - ra * Math.cos(theta) + YO + 0.5);
    return new Grid(nx, ny);
  }

  public static LocalDateTime latestBaseAt(LocalDateTime nowKst) {
    LocalDateTime sinceFirstRelease =
        nowKst.minusMinutes(RELEASE_DELAY_MINUTES).minusHours(FIRST_BASE_HOUR);
    int releases = sinceFirstRelease.getHour() / BASE_INTERVAL_HOURS;
    return sinceFirstRelease
        .toLocalDate()
        .atTime(FIRST_BASE_HOUR, 0)
        .plusHours((long) releases * BASE_INTERVAL_HOURS);
  }
}
