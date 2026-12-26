package com.farmlink.common.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class DatabaseAccountConfigTest {

  private final ApplicationContextRunner runner =
      new ApplicationContextRunner()
          .withUserConfiguration(DatabaseAccountConfig.class)
          .withPropertyValues("spring.datasource.username=farmlink_app");

  @Test
  @DisplayName("마이그레이션 계정의 이름이 앱 계정과 같으면 기동을 거부한다 (#690)")
  void rejectsSameAccount() {
    runner
        .withPropertyValues("DB_MIGRATION_USERNAME=farmlink_app")
        .run(context ->
            assertThat(context)
                .getFailure()
                .hasRootCauseMessage("DB_MIGRATION_USERNAME은 DB_USERNAME과 달라야 합니다."));
  }

  @Test
  @DisplayName("두 계정이 다르거나 마이그레이션 계정이 없으면 기동한다 (#690)")
  void acceptsSeparateOrMissingAccount() {
    runner
        .withPropertyValues("DB_MIGRATION_USERNAME=farmlink_migration")
        .run(context -> assertThat(context).hasNotFailed());
    runner
        .withPropertyValues("DB_MIGRATION_USERNAME=")
        .run(context -> assertThat(context).hasNotFailed());
  }
}
