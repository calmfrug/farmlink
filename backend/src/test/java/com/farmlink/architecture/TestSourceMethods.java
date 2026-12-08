package com.farmlink.architecture;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class TestSourceMethods {

  record Method(String name, String body) {}

  private static final Pattern METHOD =
      Pattern.compile(
          "\\n  (?:@[^\\n]*\\n  )*(?:public |private |protected )?(?:<[^>]+> )?\\w+ (\\w+)\\(");

  private TestSourceMethods() {}

  static List<Method> of(String source) {
    List<Integer> starts = new ArrayList<>();
    List<String> names = new ArrayList<>();
    Matcher m = METHOD.matcher(source);
    while (m.find()) {
      starts.add(m.start());
      names.add(m.group(1));
    }
    starts.add(source.length());
    List<Method> methods = new ArrayList<>();
    for (int i = 0; i < names.size(); i++) {
      methods.add(new Method(names.get(i), source.substring(starts.get(i), starts.get(i + 1))));
    }
    return methods;
  }
}
