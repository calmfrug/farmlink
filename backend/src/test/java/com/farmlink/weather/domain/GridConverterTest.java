package com.farmlink.weather.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class GridConverterTest {

  @ParameterizedTest
  @CsvSource({
    "37.5703777777777, 126.981641666666, 60, 127",
    "35.1032166666666, 129.034508333333, 97, 74",
    "33.4963111111111, 126.533208333333, 53, 38"
  })
  @DisplayName("[WTH-01] 기상청 격자표의 세 지점 위경도를 toGrid에 넣으면 격자표의 (nx, ny)가 나온다")
  void convertsCoordinatesToGrid(double latitude, double longitude, int nx, int ny) {
    Grid grid = GridConverter.toGrid(latitude, longitude);

    assertThat(grid).isEqualTo(new Grid(nx, ny));
  }

  @ParameterizedTest
  @CsvSource({
    "2026-12-17T02:09, 2026-12-16T23:00",
    "2026-12-17T02:10, 2026-12-17T02:00",
    "2026-12-17T05:09, 2026-12-17T02:00",
    "2026-12-17T14:10, 2026-12-17T14:00",
    "2026-12-17T23:59, 2026-12-17T23:00",
    "2026-12-17T00:10, 2026-12-16T23:00"
  })
  @DisplayName("[WTH-01] latestBaseAt은 발표시각 + 10분이 지금 이하인 가장 늦은 발표 시각을 돌려준다")
  void findsLatestAnnouncement(String now, String expected) {
    LocalDateTime nowKst = LocalDateTime.parse(now);

    LocalDateTime baseAt = GridConverter.latestBaseAt(nowKst);

    assertThat(baseAt).isEqualTo(LocalDateTime.parse(expected));
  }

  @Test
  @DisplayName("[WTH-01] latestBaseAt은 정확히 발표시각 + 10분이면 그 발표를 택한다")
  void announcementIsAvailableAtExactTenMinutes() {
    LocalDateTime baseAt = GridConverter.latestBaseAt(LocalDateTime.of(2026, 12, 17, 0, 10));

    assertThat(baseAt).isEqualTo(LocalDateTime.of(2026, 12, 16, 23, 0));
  }
}
