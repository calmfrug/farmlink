package com.farmlink.member;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("farmlink.admin")
public record RequiredAdminProperties(@NotBlank String email, @NotBlank String password) {

  @Override
  public String toString() {
    return "RequiredAdminProperties[]";
  }
}
