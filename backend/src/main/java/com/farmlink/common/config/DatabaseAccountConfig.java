package com.farmlink.common.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class DatabaseAccountConfig {

  DatabaseAccountConfig(
      @Value("${spring.datasource.username}") String appUsername,
      @Value("${DB_MIGRATION_USERNAME:}") String migrationUsername) {
    if (!migrationUsername.isEmpty() && migrationUsername.equals(appUsername)) {
      throw new IllegalStateException("DB_MIGRATION_USERNAME은 DB_USERNAME과 달라야 합니다.");
    }
  }
}
