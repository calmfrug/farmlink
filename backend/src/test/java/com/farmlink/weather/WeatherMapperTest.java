package com.farmlink.weather;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.support.IntegrationTestBase;
import com.farmlink.weather.domain.WeatherForecastRow;
import com.farmlink.weather.mapper.WeatherMapper;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class WeatherMapperTest extends IntegrationTestBase {

  private static final LocalDateTime FCST_AT = LocalDateTime.of(2026, 12, 17, 6, 0);
  private static final LocalDateTime BASE_AT = LocalDateTime.of(2026, 12, 17, 2, 0);
  private static final LocalDateTime FETCHED_AT = LocalDateTime.of(2026, 12, 17, 2, 11);

  @Autowired WeatherMapper mapper;
  @Autowired JdbcTemplate jdbc;

  @Test
  @DisplayName("[WTH-01] 같은 행을 두 번 저장하면 행이 하나다")
  void savingSameRowTwiceKeepsOneRow() {
    mapper.upsertAll(List.of(row(BASE_AT, 20, 10, 0, 1, "2.0", "강수없음", "적설없음", FETCHED_AT)));
    mapper.upsertAll(
        List.of(row(BASE_AT, 21, 11, 1, 3, "3.0", "1.0mm 미만", "1.0cm 미만", FETCHED_AT)));

    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM weather_forecast WHERE nx = 60 AND ny = 127", Long.class))
        .isEqualTo(1L);
  }

  @Test
  @DisplayName("[WTH-01] 같은 발표를 다시 저장하면 값을 갱신하고 null이었던 컬럼은 null로 덮는다")
  void sameAnnouncementUpdatesValuesIncludingNull() {
    mapper.upsertAll(List.of(row(BASE_AT, 20, 10, 0, 1, "2.0", "강수없음", "적설없음", FETCHED_AT)));

    LocalDateTime laterFetch = FETCHED_AT.plusMinutes(5);
    mapper.upsertAll(List.of(row(BASE_AT, 25, null, 2, 4, null, "1.0mm 미만", null, laterFetch)));

    Row saved = stored();
    assertThat(saved.tmp()).isEqualTo(25);
    assertThat(saved.pop()).isNull();
    assertThat(saved.pty()).isEqualTo(2);
    assertThat(saved.sky()).isEqualTo(4);
    assertThat(saved.wsd()).isNull();
    assertThat(saved.pcp()).isEqualTo("1.0mm 미만");
    assertThat(saved.sno()).isNull();
    assertThat(saved.baseAt()).isEqualTo(BASE_AT);
    assertThat(saved.fetchedAt()).isEqualTo(laterFetch);
  }

  @Test
  @DisplayName("[WTH-01] 더 새 발표를 저장하면 값과 base_at이 바뀐다")
  void newerAnnouncementReplacesValues() {
    mapper.upsertAll(List.of(row(BASE_AT, 20, 10, 0, 1, "2.0", "강수없음", "적설없음", FETCHED_AT)));

    LocalDateTime newerBase = LocalDateTime.of(2026, 12, 17, 5, 0);
    LocalDateTime newerFetch = LocalDateTime.of(2026, 12, 17, 5, 11);
    mapper.upsertAll(List.of(row(newerBase, 18, 70, 1, 3, "5.5", "1.0mm", "1.0cm", newerFetch)));

    Row saved = stored();
    assertThat(saved.tmp()).isEqualTo(18);
    assertThat(saved.pop()).isEqualTo(70);
    assertThat(saved.pty()).isEqualTo(1);
    assertThat(saved.sky()).isEqualTo(3);
    assertThat(saved.wsd()).isEqualByComparingTo(new BigDecimal("5.5"));
    assertThat(saved.pcp()).isEqualTo("1.0mm");
    assertThat(saved.sno()).isEqualTo("1.0cm");
    assertThat(saved.baseAt()).isEqualTo(newerBase);
    assertThat(saved.fetchedAt()).isEqualTo(newerFetch);
  }

  @Test
  @DisplayName("[WTH-01] 더 옛 발표를 저장하면 값과 base_at이 그대로다")
  void olderAnnouncementDoesNotReplaceValues() {
    LocalDateTime newerBase = LocalDateTime.of(2026, 12, 17, 5, 0);
    LocalDateTime newerFetch = LocalDateTime.of(2026, 12, 17, 5, 11);
    mapper.upsertAll(List.of(row(newerBase, 18, 70, 1, 3, "5.5", "1.0mm", "1.0cm", newerFetch)));

    LocalDateTime olderFetch = LocalDateTime.of(2026, 12, 17, 2, 11);
    mapper.upsertAll(List.of(row(BASE_AT, 30, 90, 4, 4, "9.9", "5.0mm", "2.0cm", olderFetch)));

    Row saved = stored();
    assertThat(saved.tmp()).isEqualTo(18);
    assertThat(saved.pop()).isEqualTo(70);
    assertThat(saved.pty()).isEqualTo(1);
    assertThat(saved.sky()).isEqualTo(3);
    assertThat(saved.wsd()).isEqualByComparingTo(new BigDecimal("5.5"));
    assertThat(saved.pcp()).isEqualTo("1.0mm");
    assertThat(saved.sno()).isEqualTo("1.0cm");
    assertThat(saved.baseAt()).isEqualTo(newerBase);
    assertThat(saved.fetchedAt()).isEqualTo(newerFetch);
  }

  @Test
  @DisplayName("[WTH-01] MAX(base_at) 조회는 격자의 더 늦은 발표 시각이고 저장이 없으면 null이다")
  void findLatestBaseAtReturnsLatestForGridOrNull() {
    LocalDateTime earlier = LocalDateTime.of(2026, 12, 17, 2, 0);
    LocalDateTime later = LocalDateTime.of(2026, 12, 17, 5, 0);
    mapper.upsertAll(List.of(rowAt(FCST_AT, earlier)));
    mapper.upsertAll(List.of(rowAt(FCST_AT.plusHours(3), later)));
    mapper.upsertAll(
        List.of(
            new WeatherForecastRow(
                61,
                127,
                FCST_AT,
                LocalDateTime.of(2026, 12, 17, 8, 0),
                20,
                null,
                null,
                null,
                null,
                null,
                null,
                FETCHED_AT)));

    assertThat(mapper.findLatestBaseAt(60, 127)).isEqualTo(later);
    assertThat(mapper.findLatestBaseAt(61, 127)).isEqualTo(LocalDateTime.of(2026, 12, 17, 8, 0));
    assertThat(mapper.findLatestBaseAt(62, 127)).isNull();
  }

  private Row stored() {
    return jdbc.queryForObject(
        "SELECT fcst_at, base_at, tmp, pop, pty, sky, wsd, pcp, sno, fetched_at"
            + " FROM weather_forecast WHERE nx = 60 AND ny = 127",
        (rs, rowNum) ->
            new Row(
                rs.getObject("fcst_at", LocalDateTime.class),
                rs.getObject("base_at", LocalDateTime.class),
                integer(rs, "tmp"),
                integer(rs, "pop"),
                integer(rs, "pty"),
                integer(rs, "sky"),
                rs.getBigDecimal("wsd"),
                rs.getString("pcp"),
                rs.getString("sno"),
                rs.getObject("fetched_at", LocalDateTime.class)));
  }

  private static Integer integer(ResultSet rs, String column) throws SQLException {
    Object value = rs.getObject(column);
    return value == null ? null : ((Number) value).intValue();
  }

  private static WeatherForecastRow row(
      LocalDateTime baseAt,
      Integer tmp,
      Integer pop,
      Integer pty,
      Integer sky,
      String wsd,
      String pcp,
      String sno,
      LocalDateTime fetchedAt) {
    return new WeatherForecastRow(
        60,
        127,
        FCST_AT,
        baseAt,
        tmp,
        pop,
        pty,
        sky,
        wsd == null ? null : new BigDecimal(wsd),
        pcp,
        sno,
        fetchedAt);
  }

  private static WeatherForecastRow rowAt(LocalDateTime fcstAt, LocalDateTime baseAt) {
    return new WeatherForecastRow(
        60, 127, fcstAt, baseAt, 20, null, null, null, null, null, null, FETCHED_AT);
  }

  private record Row(
      LocalDateTime fcstAt,
      LocalDateTime baseAt,
      Integer tmp,
      Integer pop,
      Integer pty,
      Integer sky,
      BigDecimal wsd,
      String pcp,
      String sno,
      LocalDateTime fetchedAt) {}
}
