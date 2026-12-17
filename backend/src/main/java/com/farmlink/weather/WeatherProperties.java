package com.farmlink.weather;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("farmlink.weather")
public record WeatherProperties(
    String baseUrl, String serviceKey, int connectTimeoutMs, int readTimeoutMs, int maxGrids) {

  @Override
  public String toString() {
    return "WeatherProperties[]";
  }
}
