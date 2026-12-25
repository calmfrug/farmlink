package com.farmlink.member;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

class AdminOtpPropertiesTest {

  @Test
  @DisplayName("[MEM-13] farmlink.admin.otp-required 값이 없으면 인증 앱 등록을 강제한다")
  void requiredWhenUnset() {
    Binder binder = new Binder(new MapConfigurationPropertySource(Map.of()));

    assertThat(binder.bindOrCreate("farmlink.admin", AdminOtpProperties.class).otpRequired())
        .isTrue();
  }
}
