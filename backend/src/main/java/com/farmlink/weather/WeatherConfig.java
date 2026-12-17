package com.farmlink.weather;

import com.farmlink.weather.service.FakeForecastClient;
import com.farmlink.weather.service.KmaForecastClient;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

@Configuration
@EnableConfigurationProperties(WeatherProperties.class)
public class WeatherConfig {

  @Bean
  @Profile("!prod")
  FakeForecastClient fakeForecastClient() {
    return new FakeForecastClient();
  }

  @Bean
  @Profile("prod")
  KmaForecastClient kmaForecastClient(WeatherProperties properties) {
    return new KmaForecastClient(properties);
  }
}
