package com.farmlink.architecture;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

final class TestSourceMethods {

  record Method(String name, String body) {}

  private static final Pattern METHOD =
      Pattern.compile(
          "\\n  (?:@[^\\n]*\\n  )*(?:public |private |protected )?(?:<[^>]+> )?\\w+ (\\w+)\\(");

  private static final Pattern CALLED_NAME = Pattern.compile("\\b(\\w+)\\(");
  private static final Pattern NOT_CODE =
      Pattern.compile(
          "(?s:\"\"\".*?\"\"\")|\"(?:[^\"\\\\\\n]|\\\\.)*\"|'(?:[^'\\\\\\n]|\\\\.)*'"
              + "|(?s:/\\*.*?\\*/)|//[^\\n]*|(?m:^[ \\t]*@[^\\n]*)");

  private TestSourceMethods() {}

  static String codeOnly(String body) {
    return NOT_CODE.matcher(body).replaceAll(m -> " " + m.group().replaceAll("[^\\n]", ""));
  }

  static Stream<Method> withCalledHelpers(Method method, List<Method> all) {
    Set<String> called = new HashSet<>();
    Matcher m = CALLED_NAME.matcher(method.body());
    while (m.find()) {
      called.add(m.group(1));
    }
    return Stream.concat(
        Stream.of(method),
        all.stream().filter(other -> other != method && called.contains(other.name())));
  }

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
