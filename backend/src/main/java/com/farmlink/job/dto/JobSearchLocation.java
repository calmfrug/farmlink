package com.farmlink.job.dto;

import java.util.List;

public record JobSearchLocation(
    double lat,
    double lng,
    int radiusKm,
    double minLat,
    double maxLat,
    double minLng,
    double maxLng) {

  public static final List<Integer> RADIUS_KM = List.of(1, 3, 5, 10, 20, 50);
  public static final int DEFAULT_RADIUS_KM = 10;
  private static final double KM_PER_LATITUDE_DEGREE = 110.0;

  public static JobSearchLocation of(double lat, double lng, int radiusKm) {
    double dLat = radiusKm / KM_PER_LATITUDE_DEGREE;
    double dLng = radiusKm / (KM_PER_LATITUDE_DEGREE * Math.cos(Math.toRadians(lat)));
    return new JobSearchLocation(
        lat, lng, radiusKm, lat - dLat, lat + dLat, lng - dLng, lng + dLng);
  }
}
