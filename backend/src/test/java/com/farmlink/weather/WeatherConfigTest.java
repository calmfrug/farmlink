package com.farmlink.weather;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.weather.service.FakeForecastClient;
import com.farmlink.weather.service.ForecastClient;
import com.farmlink.weather.service.KmaForecastClient;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class WeatherConfigTest {

  private final ApplicationContextRunner runner =
      new ApplicationContextRunner()
          .withUserConfiguration(WeatherConfig.class)
          .withInitializer(new ConfigDataApplicationContextInitializer());

  @ParameterizedTest
  @ValueSource(strings = {"local", "demo", "e2e", "test"})
  @DisplayName("[WTH-01] local·demo·e2e·test 프로필은 FakeForecastClient 빈을 만든다")
  void nonProdProfilesUseFakeClient(String profile) {
    runner
        .withPropertyValues("spring.profiles.active=" + profile, "KMA_SERVICE_KEY=test-key")
        .run(context -> {
          assertThat(context).hasNotFailed();
          assertThat(context).hasSingleBean(FakeForecastClient.class);
          assertThat(context).doesNotHaveBean(KmaForecastClient.class);
          assertThat(context.getBean(ForecastClient.class)).isInstanceOf(FakeForecastClient.class);
        });
  }

  @ParameterizedTest
  @ValueSource(strings = {"local", "demo", "e2e", "test"})
  @DisplayName("[WTH-01] local·demo·e2e·test 프로필은 KMA_SERVICE_KEY가 없어도 서비스 키가 fake이고 격자 상한이 1000이다")
  void nonProdProfilesUseFakeServiceKeyWithoutEnv(String profile) {
    runner
        .withPropertyValues("spring.profiles.active=" + profile)
        .run(context -> {
          assertThat(context).hasNotFailed();
          WeatherProperties properties = context.getBean(WeatherProperties.class);

          assertThat(properties.serviceKey()).isEqualTo("fake");
          assertThat(properties.maxGrids()).isEqualTo(1000);
        });
  }

  @Test
  @DisplayName("[WTH-01] prod 프로필은 KMA_SERVICE_KEY가 비어 있을 때 서비스 키가 빈 값 그대로이고 격자 상한은 1000이다")
  void prodProfileKeepsBlankServiceKey() {
    runner
        .withPropertyValues("spring.profiles.active=prod", "KMA_SERVICE_KEY=")
        .run(context -> {
          assertThat(context).hasNotFailed();
          WeatherProperties properties = context.getBean(WeatherProperties.class);

          assertThat(properties.serviceKey()).isEmpty();
          assertThat(properties.maxGrids()).isEqualTo(1000);
        });
  }

  @Test
  @DisplayName("[WTH-01] prod 프로필은 서비스 키가 비어 있어도 KmaForecastClient 빈을 만들고 기동한다")
  void prodProfileUsesKmaClientEvenWithBlankKey() {
    runner
        .withPropertyValues("spring.profiles.active=prod", "KMA_SERVICE_KEY=")
        .run(context -> {
          assertThat(context).hasNotFailed();
          assertThat(context).hasSingleBean(KmaForecastClient.class);
          assertThat(context).doesNotHaveBean(FakeForecastClient.class);
          assertThat(context.getBean(ForecastClient.class)).isInstanceOf(KmaForecastClient.class);
        });
  }

  @Test
  @DisplayName("[WTH-01] prod 프로필의 날씨 설정값은 application.yml의 환경 변수·기본값이고 키는 문자열에 없다")
  void prodProfileBindsWeatherPropertiesWithoutLeakingKey() {
    runner
        .withPropertyValues("spring.profiles.active=prod", "KMA_SERVICE_KEY=test-key")
        .run(context -> {
          assertThat(context).hasNotFailed();
          WeatherProperties properties = context.getBean(WeatherProperties.class);

          assertThat(properties.serviceKey()).isEqualTo("test-key");
          assertThat(properties.baseUrl())
              .isEqualTo("https://apis.data.go.kr/1360000/VilageFcstInfoService_2.0");
          assertThat(properties.connectTimeoutMs()).isEqualTo(3000);
          assertThat(properties.readTimeoutMs()).isEqualTo(5000);
          assertThat(properties.maxGrids()).isEqualTo(1000);
          assertThat(properties.toString())
              .isEqualTo("WeatherProperties[]")
              .doesNotContain("test-key");
        });
  }
}
