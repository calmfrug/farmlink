package com.farmlink.notification.dto;

public final class NotificationInputRules {

  public static final String REQUIRED = "필수 항목입니다. 값을 입력하거나 고르세요.";
  public static final String ENDPOINT_MESSAGE = "푸시 구독 주소가 올바르지 않습니다. 푸시 알림을 껐다가 다시 켜세요.";
  public static final String KEY_MESSAGE = "푸시 구독 키가 올바르지 않습니다. 푸시 알림을 껐다가 다시 켜세요.";
  public static final String P256DH_REGEX = "B[A-Za-z0-9_-]{86}";
  public static final String AUTH_REGEX = "[A-Za-z0-9_-]{22}";

  private NotificationInputRules() {}
}
