package com.farmlink.architecture;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class InvalidInputAssertionRule {

  private static final Pattern METHOD =
      Pattern.compile(
          "\\n  (?:@[^\\n]*\\n  )*(?:public |private |protected )?(?:<[^>]+> )?\\w+ (\\w+)\\(");
  private static final Pattern FIELD_ASSERT = Pattern.compile("fieldErrors\\[[^\\]]*\\]\\.field");
  private static final Pattern MESSAGE_ASSERT =
      Pattern.compile("fieldErrors\\[[^\\]]*\\]\\.message");

  private InvalidInputAssertionRule() {}

  static List<String> methodsMissingMessage(String source) {
    List<Integer> starts = new ArrayList<>();
    List<String> names = new ArrayList<>();
    Matcher m = METHOD.matcher(source);
    while (m.find()) {
      starts.add(m.start());
      names.add(m.group(1));
    }
    starts.add(source.length());
    List<String> missing = new ArrayList<>();
    for (int i = 0; i < names.size(); i++) {
      String body = source.substring(starts.get(i), starts.get(i + 1));
      if (body.contains("\"INVALID_INPUT\"")
          && FIELD_ASSERT.matcher(body).find()
          && !MESSAGE_ASSERT.matcher(body).find()) {
        missing.add(names.get(i));
      }
    }
    return missing;
  }
}
