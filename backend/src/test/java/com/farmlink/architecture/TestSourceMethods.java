package com.farmlink.architecture;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class TestSourceMethods {

  private static final Pattern METHOD =
      Pattern.compile(
          "\\n  (?:@[^\\n]*\\n  )*(?:public |private |protected )?(?:<[^>]+> )?\\w+ (\\w+)\\(");

  private TestSourceMethods() {}

  static Map<String, String> bodiesByName(String source) {
    List<Integer> starts = new ArrayList<>();
    List<String> names = new ArrayList<>();
    Matcher m = METHOD.matcher(source);
    while (m.find()) {
      starts.add(m.start());
      names.add(m.group(1));
    }
    starts.add(source.length());
    Map<String, String> bodies = new LinkedHashMap<>();
    for (int i = 0; i < names.size(); i++) {
      bodies.merge(
          names.get(i), source.substring(starts.get(i), starts.get(i + 1)), String::concat);
    }
    return bodies;
  }
}
