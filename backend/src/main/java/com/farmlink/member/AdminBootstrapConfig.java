package com.farmlink.member;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

@Configuration
@EnableConfigurationProperties(AdminProperties.class)
public class AdminBootstrapConfig {

  @Configuration
  @Profile({"demo", "e2e", "prod"})
  @EnableConfigurationProperties(RequiredAdminProperties.class)
  static class RequiredInDeployedProfiles {}
}
