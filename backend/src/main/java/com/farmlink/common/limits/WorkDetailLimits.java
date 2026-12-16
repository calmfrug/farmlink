package com.farmlink.common.limits;

public final class WorkDetailLimits {

  public static final int WORK_DETAIL_MAX = 30;
  public static final String WORK_DETAIL_MESSAGE = "세부 작업은 " + WORK_DETAIL_MAX + "자 이하로 입력하세요.";

  public static String normalize(String value) {
    if (value == null) {
      return null;
    }
    String stripped = value.strip();
    return stripped.isEmpty() ? null : stripped;
  }

  private WorkDetailLimits() {}
}
