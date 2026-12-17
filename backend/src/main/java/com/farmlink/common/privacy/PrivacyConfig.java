package com.farmlink.common.privacy;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(PrivacyProperties.class)
public class PrivacyConfig {

  @Bean
  PhoneCipher phoneCipher(PrivacyProperties properties) {
    return new PhoneCipher(properties.keys(), properties.activeKeyVersion());
  }
}
