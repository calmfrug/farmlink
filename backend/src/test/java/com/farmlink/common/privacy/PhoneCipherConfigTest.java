package com.farmlink.common.privacy;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class PhoneCipherConfigTest {

  private static final String KEY_1 =
      Base64.getEncoder().encodeToString("0".repeat(32).getBytes(StandardCharsets.UTF_8));
  private static final String KEY_2 =
      Base64.getEncoder().encodeToString("2".repeat(32).getBytes(StandardCharsets.UTF_8));
  private static final String SHORT_KEY =
      Base64.getEncoder().encodeToString("short".getBytes(StandardCharsets.UTF_8));

  private final ApplicationContextRunner runner =
      new ApplicationContextRunner()
          .withUserConfiguration(PrivacyConfig.class)
          .withInitializer(new ConfigDataApplicationContextInitializer());

  static Stream<String> deployedProfiles() {
    return Stream.of("demo", "e2e", "prod");
  }

  @ParameterizedTest
  @MethodSource("deployedProfiles")
  @DisplayName(
      "[PRV-01] Given demo·e2e·prod 프로필과 PRIVACY_ENCRYPTION_KEYS·PRIVACY_ACTIVE_KEY_VERSION, When 컨텍스트 기동, Then PhoneCipher가 활성 접두사 v1로 뜨고 설정 toString에 키가 없다")
  void deployedProfilesStartWithEnvironmentKeys(String profile) {
    runner
        .withPropertyValues(
            "spring.profiles.active=" + profile,
            "PRIVACY_ENCRYPTION_KEYS=1=" + KEY_1,
            "PRIVACY_ACTIVE_KEY_VERSION=1")
        .run(context -> {
          assertThat(context).hasNotFailed();
          assertThat(context.getBean(PhoneCipher.class).activePrefix()).isEqualTo("v1:");
          PrivacyProperties properties = context.getBean(PrivacyProperties.class);
          assertThat(properties.toString()).isEqualTo("PrivacyProperties[]").doesNotContain(KEY_1);
        });
  }

  @ParameterizedTest
  @MethodSource("deployedProfiles")
  @DisplayName(
      "[PRV-01] Given demo·e2e·prod 프로필과 빈 PRIVACY_ENCRYPTION_KEYS, When 컨텍스트 기동, Then 기동이 실패한다")
  void blankKeysFailStartup(String profile) {
    runner
        .withPropertyValues(
            "spring.profiles.active=" + profile,
            "PRIVACY_ENCRYPTION_KEYS=",
            "PRIVACY_ACTIVE_KEY_VERSION=1")
        .run(context -> {
          assertThat(context).hasFailed();
        });
  }

  @ParameterizedTest
  @MethodSource("deployedProfiles")
  @DisplayName(
      "[PRV-01] Given demo·e2e·prod 프로필과 빈 PRIVACY_ACTIVE_KEY_VERSION, When 컨텍스트 기동, Then 기동이 실패한다")
  void blankActiveVersionFailsStartup(String profile) {
    runner
        .withPropertyValues(
            "spring.profiles.active=" + profile,
            "PRIVACY_ENCRYPTION_KEYS=1=" + KEY_1,
            "PRIVACY_ACTIVE_KEY_VERSION=")
        .run(context -> {
          assertThat(context).hasFailed();
        });
  }

  @ParameterizedTest
  @MethodSource("deployedProfiles")
  @DisplayName("[PRV-01] Given 활성 버전의 키가 목록에 없는 설정, When 컨텍스트 기동, Then 기동이 실패하고 예외 메시지에 키 값이 없다")
  void missingActiveKeyFailsStartupWithoutLeakingKey(String profile) {
    runner
        .withPropertyValues(
            "spring.profiles.active=" + profile,
            "PRIVACY_ENCRYPTION_KEYS=1=" + KEY_1,
            "PRIVACY_ACTIVE_KEY_VERSION=2")
        .run(context -> {
          assertThat(context).hasFailed();
          assertThat(messages(context.getStartupFailure()))
              .noneMatch(message -> message.contains(KEY_1));
        });
  }

  @ParameterizedTest
  @MethodSource("deployedProfiles")
  @DisplayName("[PRV-01] Given 32바이트가 아닌 키 설정, When 컨텍스트 기동, Then 기동이 실패하고 예외 메시지에 키 값이 없다")
  void wrongKeyLengthFailsStartupWithoutLeakingKey(String profile) {
    runner
        .withPropertyValues(
            "spring.profiles.active=" + profile,
            "PRIVACY_ENCRYPTION_KEYS=1=" + SHORT_KEY,
            "PRIVACY_ACTIVE_KEY_VERSION=1")
        .run(context -> {
          assertThat(context).hasFailed();
          assertThat(messages(context.getStartupFailure()))
              .noneMatch(message -> message.contains(SHORT_KEY));
        });
  }

  @ParameterizedTest
  @MethodSource("fakeKeyProfiles")
  @DisplayName("[PRV-01] Given local·test 프로필, When 환경 변수 없이 컨텍스트 기동, Then 파일의 가짜 키 버전 1로 뜬다")
  void localAndTestUseFileFakeKey(String profile) {
    runner
        .withPropertyValues("spring.profiles.active=" + profile)
        .run(context -> {
          assertThat(context).hasNotFailed();
          assertThat(context.getBean(PhoneCipher.class).activePrefix()).isEqualTo("v1:");
        });
  }

  static Stream<String> fakeKeyProfiles() {
    return Stream.of("local", "test");
  }

  @Test
  @DisplayName("[PRV-01] Given 중복 버전 키 설정, When 컨텍스트 기동, Then 기동이 실패하고 예외 메시지에 키 값이 없다")
  void duplicateKeyVersionFailsStartupWithoutLeakingKey() {
    runner
        .withPropertyValues(
            "spring.profiles.active=prod",
            "PRIVACY_ENCRYPTION_KEYS=1=" + KEY_1 + ",1=" + KEY_2,
            "PRIVACY_ACTIVE_KEY_VERSION=1")
        .run(context -> {
          assertThat(context).hasFailed();
          assertThat(messages(context.getStartupFailure()))
              .noneMatch(message -> message.contains(KEY_1));
          assertThat(messages(context.getStartupFailure()))
              .noneMatch(message -> message.contains(KEY_2));
        });
  }

  private static List<String> messages(Throwable throwable) {
    List<String> messages = new ArrayList<>();
    Throwable current = throwable;
    while (current != null) {
      if (current.getMessage() != null) {
        messages.add(current.getMessage());
      }
      current = current.getCause();
    }
    return messages;
  }
}
