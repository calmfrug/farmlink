package com.farmlink.support;

import com.farmlink.job.service.JobWeatherProvider;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

public final class WeatherProviders {

  private WeatherProviders() {}

  public static ObjectProvider<JobWeatherProvider> none() {
    return new StaticListableBeanFactory().getBeanProvider(JobWeatherProvider.class);
  }
}
