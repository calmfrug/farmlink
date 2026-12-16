package com.farmlink.notification.service;

import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.common.exception.FieldError;
import com.farmlink.notification.PushProperties;
import com.farmlink.notification.dto.NotificationInputRules;
import com.farmlink.notification.dto.NotificationSetting;
import com.farmlink.notification.dto.PushSubscriptionRequest;
import com.farmlink.notification.mapper.PushSubscriptionMapper;
import java.net.URI;
import java.net.URISyntaxException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PushSubscriptionService {

  private static final int MAX_SUBSCRIPTIONS = 5;

  private final PushSubscriptionMapper mapper;
  private final PushProperties properties;
  private final Clock clock;

  public PushSubscriptionService(
      PushSubscriptionMapper mapper, PushProperties properties, Clock clock) {
    this.mapper = mapper;
    this.properties = properties;
    this.clock = clock;
  }

  public String publicKey() {
    String key = properties.vapidPublicKey();
    return key == null ? "" : key;
  }

  @Transactional
  public NotificationSetting subscribe(Long memberId, PushSubscriptionRequest request) {
    validateEndpoint(request.endpoint());
    LocalDateTime now = now();
    mapper.upsertSubscription(memberId, request.endpoint(), request.p256dh(), request.auth(), now);
    long count = mapper.countByMember(memberId);
    if (count > MAX_SUBSCRIPTIONS) {
      mapper.deleteOldest(memberId, (int) (count - MAX_SUBSCRIPTIONS));
    }
    return setting(memberId);
  }

  @Transactional
  public void unsubscribe(Long memberId, String endpoint) {
    mapper.deleteByMemberAndEndpoint(memberId, endpoint);
  }

  @Transactional(readOnly = true)
  public NotificationSetting getSetting(Long memberId) {
    return setting(memberId);
  }

  @Transactional
  public NotificationSetting updateSetting(Long memberId, boolean pushEnabled) {
    mapper.upsertSetting(memberId, pushEnabled, now());
    return setting(memberId);
  }

  private void validateEndpoint(String endpoint) {
    if (endpoint == null || endpoint.chars().anyMatch(c -> c < 0x21 || c > 0x7E)) {
      throw invalidEndpoint();
    }
    URI uri;
    try {
      uri = new URI(endpoint);
    } catch (URISyntaxException e) {
      throw invalidEndpoint();
    }
    String host = uri.getHost();
    if (!"https".equalsIgnoreCase(uri.getScheme())
        || uri.getRawUserInfo() != null
        || host == null
        || host.isEmpty()
        || !isAllowedHost(host)) {
      throw invalidEndpoint();
    }
  }

  private boolean isAllowedHost(String host) {
    String lower = host.toLowerCase(Locale.ROOT);
    return properties.allowedHosts().stream()
        .map(item -> item.trim().toLowerCase(Locale.ROOT))
        .filter(item -> !item.isEmpty())
        .anyMatch(item -> lower.equals(item) || lower.endsWith("." + item));
  }

  private static BusinessException invalidEndpoint() {
    return new BusinessException(
        ErrorCode.INVALID_INPUT,
        ErrorCode.INVALID_INPUT.message(),
        List.of(new FieldError("endpoint", NotificationInputRules.ENDPOINT_MESSAGE)));
  }

  private NotificationSetting setting(Long memberId) {
    Boolean pushEnabled = mapper.findPushEnabled(memberId);
    int count = Math.toIntExact(mapper.countByMember(memberId));
    return new NotificationSetting(pushEnabled == null || pushEnabled, count);
  }

  private LocalDateTime now() {
    return LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
  }
}
