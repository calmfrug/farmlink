package com.farmlink.weather.domain;

import java.math.BigDecimal;
import java.time.LocalDate;

public record ForecastTarget(BigDecimal latitude, BigDecimal longitude, LocalDate workDate) {}
