package com.farmlink.common.privacy;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("farmlink.privacy")
public record PrivacyProperties(@NotBlank String keys, @NotNull Integer activeKeyVersion) {

  @Override
  public String toString() {
    return "PrivacyProperties[]";
  }
}
