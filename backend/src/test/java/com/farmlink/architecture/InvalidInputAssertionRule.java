package com.farmlink.architecture;

import java.util.List;
import java.util.regex.Pattern;

final class InvalidInputAssertionRule {

  private static final Pattern FIELD_ASSERT = Pattern.compile("fieldErrors\\[[^\\]]*\\]\\.field");
  private static final Pattern MESSAGE_ASSERT =
      Pattern.compile("fieldErrors\\[[^\\]]*\\]\\.message");

  private InvalidInputAssertionRule() {}

  static List<String> methodsMissingMessage(String source) {
    return TestSourceMethods.bodiesByName(source).entrySet().stream()
        .filter(e -> e.getValue().contains("\"INVALID_INPUT\""))
        .filter(e -> FIELD_ASSERT.matcher(e.getValue()).find())
        .filter(e -> !MESSAGE_ASSERT.matcher(e.getValue()).find())
        .map(e -> e.getKey())
        .toList();
  }

  static List<String> requestsMissingFieldErrors(String source) {
    return TestSourceMethods.bodiesByName(source).entrySet().stream()
        .filter(e -> e.getValue().contains("\"INVALID_INPUT\""))
        .filter(e -> e.getValue().contains(".andExpect("))
        .filter(e -> !e.getValue().contains("fieldErrors"))
        .map(e -> e.getKey())
        .toList();
  }
}
