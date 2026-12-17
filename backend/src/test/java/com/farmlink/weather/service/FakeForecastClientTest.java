package com.farmlink.weather.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.farmlink.weather.domain.ForecastConverter;
import com.farmlink.weather.domain.ForecastException;
import com.farmlink.weather.domain.WeatherForecastRow;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class FakeForecastClientTest {

  private static final LocalDateTime BASE_AT = LocalDateTime.of(2026, 12, 16, 23, 0);

  private final FakeForecastClient client = new FakeForecastClient();

  @Test
  @DisplayName("[WTH-01] 가짜 클라이언트는 발표 다음 시각부터 72시간의 예보를 준다")
  void returnsHourlyForecasts() {
    List<WeatherForecastRow> rows =
        ForecastConverter.toRows(client.fetch(60, 127, BASE_AT), 60, 127, BASE_AT, BASE_AT);

    assertThat(rows).hasSize(72);
    assertThat(rows.getFirst().fcstAt()).isEqualTo(BASE_AT.plusHours(1));
    assertThat(rows.getLast().fcstAt()).isEqualTo(BASE_AT.plusHours(72));
  }

  @Test
  @DisplayName("[WTH-01] 실패하도록 정한 격자만 ForecastException이고 되돌리면 예보를 준다")
  void failsOnlyForChosenGrid() {
    client.failFor(60, 127);

    assertThatThrownBy(() -> client.fetch(60, 127, BASE_AT)).isInstanceOf(ForecastException.class);
    assertThat(client.fetch(97, 74, BASE_AT)).isNotEmpty();

    client.clearFailures();
    assertThat(client.fetch(60, 127, BASE_AT)).isNotEmpty();
  }
}
