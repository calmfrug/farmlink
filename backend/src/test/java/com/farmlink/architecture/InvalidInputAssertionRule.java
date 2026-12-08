package com.farmlink.architecture;

import java.util.List;
import java.util.regex.Pattern;

final class InvalidInputAssertionRule {

  private static final Pattern FIELD_ASSERT = Pattern.compile("fieldErrors\\[[^\\]]*\\]\\.field");
  private static final Pattern MESSAGE_ASSERT =
      Pattern.compile("fieldErrors\\[[^\\]]*\\]\\.message");

  private InvalidInputAssertionRule() {}

  static List<String> methodsMissingMessage(String source) {
    return TestSourceMethods.of(source).stream()
        .filter(m -> m.body().contains("\"INVALID_INPUT\""))
        .filter(m -> FIELD_ASSERT.matcher(m.body()).find())
        .filter(m -> !MESSAGE_ASSERT.matcher(m.body()).find())
        .map(TestSourceMethods.Method::name)
        .toList();
  }

  static List<String> requestsMissingFieldErrors(String source) {
    return TestSourceMethods.of(source).stream()
        .filter(m -> m.body().contains("\"INVALID_INPUT\""))
        .filter(m -> m.body().contains(".andExpect("))
        .filter(m -> !m.body().contains("fieldErrors"))
        .map(TestSourceMethods.Method::name)
        .toList();
  }
}
