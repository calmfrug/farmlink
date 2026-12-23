package com.farmlink.notification;

import com.farmlink.notification.mapper.NotificationOutboxMapper;
import com.farmlink.notification.service.PushChannel;
import com.farmlink.notification.service.PushOutboxSender;
import com.farmlink.notification.service.PushSubscriptionService;
import com.farmlink.notification.service.RecordingPushChannel;
import com.farmlink.notification.service.WebPushChannel;
import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.core.type.AnnotatedTypeMetadata;

@Configuration
@EnableConfigurationProperties(PushProperties.class)
public class PushConfig {

  private static final Logger log = LoggerFactory.getLogger(PushConfig.class);

  public PushConfig(Environment environment) {
    if (environment.acceptsProfiles(Profiles.of("prod")) && !vapidConfigured(environment)) {
      log.info("VAPID 설정이 비어 있어 푸시 발송기를 켜지 않습니다.");
    }
  }

  @Bean
  @Profile("!prod")
  RecordingPushChannel recordingPushChannel() {
    return new RecordingPushChannel();
  }

  @Bean
  @Profile("prod")
  @Conditional(WebPushCondition.class)
  WebPushChannel webPushChannel(PushProperties properties, Clock clock) {
    return new WebPushChannel(properties, clock);
  }

  @Bean
  @ConditionalOnBean(PushChannel.class)
  PushOutboxSender pushOutboxSender(
      NotificationOutboxMapper outboxMapper,
      PushSubscriptionService subscriptionService,
      PushChannel channel,
      PushProperties properties,
      Clock clock) {
    return new PushOutboxSender(outboxMapper, subscriptionService, channel, properties, clock);
  }

  private static boolean vapidConfigured(Environment environment) {
    return configured(environment.getProperty("farmlink.push.vapid-public-key"))
        && configured(environment.getProperty("farmlink.push.vapid-private-key"))
        && configured(environment.getProperty("farmlink.push.vapid-subject"));
  }

  private static boolean configured(String value) {
    return value != null && !value.isBlank();
  }

  static final class WebPushCondition implements Condition {

    @Override
    public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
      return vapidConfigured(context.getEnvironment());
    }
  }
}
