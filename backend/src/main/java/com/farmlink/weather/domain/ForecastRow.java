package com.farmlink.weather.domain;

import java.time.LocalDateTime;

public record ForecastRow(String category, LocalDateTime fcstAt, String value) {}
