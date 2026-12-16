package com.farmlink.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.farmlink.notification.mapper.NotificationOutboxMapper;
import com.farmlink.notification.service.PushChannel;
import com.farmlink.notification.service.PushOutboxSender;
import com.farmlink.notification.service.PushSubscriptionService;
import com.farmlink.notification.service.RecordingPushChannel;
import com.farmlink.notification.service.WebPushChannel;
import java.time.Clock;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class PushConfigTest {

  private final ApplicationContextRunner baseRunner =
      new ApplicationContextRunner()
          .withUserConfiguration(PushConfig.class)
          .withInitializer(new ConfigDataApplicationContextInitializer())
          .withBean(Clock.class, Clock::systemUTC)
          .withBean(NotificationOutboxMapper.class, () -> mock(NotificationOutboxMapper.class))
          .withBean(PushSubscriptionService.class, () -> mock(PushSubscriptionService.class));

  private ApplicationContextRunner runner(
      String profile, String publicKey, String privateKey, String subject) {
    return baseRunner.withPropertyValues(
        "spring.profiles.active=" + profile,
        "VAPID_PUBLIC_KEY=" + publicKey,
        "VAPID_PRIVATE_KEY=" + privateKey,
        "VAPID_SUBJECT=" + subject);
  }

  @ParameterizedTest
  @ValueSource(strings = {"local", "demo", "e2e", "test"})
  @DisplayName("[NOT-04] local·demo·e2e·test 프로필은 키가 없어도 RecordingPushChannel과 발송기를 만든다")
  void nonProdProfilesUseRecordingChannel(String profile) {
    runner(profile, "", "", "")
        .run(context -> {
          assertThat(context).hasNotFailed();
          assertThat(context).hasSingleBean(RecordingPushChannel.class);
          assertThat(context).doesNotHaveBean(WebPushChannel.class);
          assertThat(context).hasSingleBean(PushOutboxSender.class);
          assertThat(context.getBean(PushChannel.class)).isInstanceOf(RecordingPushChannel.class);
        });
  }

  @Test
  @DisplayName("[NOT-04] prod 프로필이고 VAPID 값 셋이 있으면 WebPushChannel과 발송기를 만든다")
  void prodWithAllVapidValuesUsesWebPushChannel() {
    VapidKeys.Keys vapid = VapidKeys.generate();
    runner("prod", vapid.publicKey(), vapid.privateKey(), "mailto:ops@farmlink.test")
        .run(context -> {
          assertThat(context).hasNotFailed();
          assertThat(context).hasSingleBean(WebPushChannel.class);
          assertThat(context).doesNotHaveBean(RecordingPushChannel.class);
          assertThat(context).hasSingleBean(PushOutboxSender.class);
          assertThat(context.getBean(PushChannel.class)).isInstanceOf(WebPushChannel.class);
        });
  }

  @ParameterizedTest
  @ValueSource(strings = {"VAPID_PUBLIC_KEY", "VAPID_PRIVATE_KEY", "VAPID_SUBJECT"})
  @DisplayName("[NOT-04] prod 프로필에서 VAPID 값 셋 중 하나가 비면 발송기를 켜지 않는다")
  void prodWithBlankVapidValueDisablesSender(String blankName) {
    VapidKeys.Keys vapid = VapidKeys.generate();
    String publicKey = "VAPID_PUBLIC_KEY".equals(blankName) ? "" : vapid.publicKey();
    String privateKey = "VAPID_PRIVATE_KEY".equals(blankName) ? "" : vapid.privateKey();
    String subject = "VAPID_SUBJECT".equals(blankName) ? "" : "mailto:ops@farmlink.test";
    runner("prod", publicKey, privateKey, subject)
        .run(context -> {
          assertThat(context).hasNotFailed();
          assertThat(context).doesNotHaveBean(PushChannel.class);
          assertThat(context).doesNotHaveBean(PushOutboxSender.class);
        });
  }

  @Test
  @DisplayName("[NOT-04] prod 프로필에서 VAPID 키가 서로 짝이 아니면 키를 남기지 않고 기동이 실패한다")
  void prodWithMismatchedKeysFailsWithoutLeakingKeys() {
    VapidKeys.Keys first = VapidKeys.generate();
    VapidKeys.Keys second = VapidKeys.generate();
    String publicKey = first.publicKey();
    String privateKey = second.privateKey();
    runner("prod", publicKey, privateKey, "mailto:ops@farmlink.test")
        .run(context -> {
          assertThat(context).hasFailed();
          Throwable root = context.getStartupFailure();
          while (root.getCause() != null) {
            root = root.getCause();
          }
          assertThat(root).isInstanceOf(IllegalStateException.class);
          assertThat(root.getMessage()).doesNotContain(publicKey).doesNotContain(privateKey);
          assertThat(root.getCause()).isNull();
        });
  }

  @Test
  @DisplayName("[NOT-04] prod 프로필에서 VAPID 키 형식이 틀리면 키를 남기지 않고 기동이 실패한다")
  void prodWithMalformedKeyFailsWithoutLeakingKeys() {
    String malformed = "not-a-valid-vapid-key";
    runner("prod", malformed, malformed, "mailto:ops@farmlink.test")
        .run(context -> {
          assertThat(context).hasFailed();
          Throwable root = context.getStartupFailure();
          while (root.getCause() != null) {
            root = root.getCause();
          }
          assertThat(root).isInstanceOf(IllegalStateException.class);
          assertThat(root.getMessage()).doesNotContain(malformed);
        });
  }

  @Test
  @DisplayName("[NOT-04] prod 프로필에서 VAPID_SUBJECT가 mailto:나 https:로 시작하지 않으면 키와 값을 남기지 않고 기동이 실패한다")
  void prodWithInvalidSubjectFailsWithoutLeakingValues() {
    VapidKeys.Keys vapid = VapidKeys.generate();
    String subject = "ops@farmlink.test";
    runner("prod", vapid.publicKey(), vapid.privateKey(), subject)
        .run(context -> {
          assertThat(context).hasFailed();
          Throwable root = context.getStartupFailure();
          while (root.getCause() != null) {
            root = root.getCause();
          }
          assertThat(root).isInstanceOf(IllegalStateException.class);
          assertThat(root.getMessage())
              .doesNotContain(vapid.publicKey())
              .doesNotContain(vapid.privateKey())
              .doesNotContain(subject);
        });
  }

  @Test
  @DisplayName("[NOT-04] prod 프로필에서 VAPID_SUBJECT가 https://로 시작하면 기동한다")
  void prodWithHttpsSubjectStarts() {
    VapidKeys.Keys vapid = VapidKeys.generate();
    runner("prod", vapid.publicKey(), vapid.privateKey(), "https://farmlink.test/push")
        .run(context -> {
          assertThat(context).hasNotFailed();
          assertThat(context).hasSingleBean(WebPushChannel.class);
          assertThat(context).hasSingleBean(PushOutboxSender.class);
        });
  }
}
