package com.farmlink.architecture;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class AbsenceAssertionRule {

  private static final Pattern ABSENCE =
      Pattern.compile(
          "not\\((?:hasItem|hasItems|containsString|contains|hasKey)\\(|\\.doesNotExist\\(\\)");

  private static final Pattern VALUE_ABSENCE = Pattern.compile("\\.doesNotContain(?:Key)?\\(");
  private static final Pattern VALUE_PRESENCE =
      Pattern.compile(
          "\\.(?:contains|containsKey|containsKeys|containsEntry|containsExactly|containsOnly"
              + "|containsPattern|isNotEmpty|hasSize|isEqualTo|startsWith|matches|isInstanceOf)\\(");

  private AbsenceAssertionRule() {}

  static List<String> methodsWithUnguardedValueAbsence(String source) {
    return TestSourceMethods.of(source).stream()
        .filter(method -> !valueAbsenceIsGuarded(method.body()))
        .map(TestSourceMethods.Method::name)
        .toList();
  }

  private static boolean valueAbsenceIsGuarded(String body) {
    int seen = 0;
    for (String statement : body.split(";")) {
      if (statement.contains("assertThat(")
          && !statement.contains("perform(")
          && VALUE_ABSENCE.matcher(statement).find()) {
        return VALUE_PRESENCE.matcher(body.substring(0, seen) + statement).find();
      }
      seen += statement.length() + 1;
    }
    return true;
  }

  static List<String> statementsMissingStatus(String source) {
    List<String> missing = new ArrayList<>();
    for (String statement : source.split(";")) {
      Matcher m = ABSENCE.matcher(statement);
      if (m.find()
          && statement.contains("perform(")
          && !statement.substring(0, m.start()).contains("status()")) {
        missing.add(statement.strip().replaceAll("\\s+", " "));
      }
    }
    return missing;
  }
}
