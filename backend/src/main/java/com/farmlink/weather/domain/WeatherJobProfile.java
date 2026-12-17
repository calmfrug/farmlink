package com.farmlink.weather.domain;

import java.math.BigDecimal;
import java.time.LocalTime;

public record WeatherJobProfile(BigDecimal latitude, BigDecimal longitude, LocalTime startTime) {}
