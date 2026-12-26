package com.farmlink.architecture;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaCodeUnit;
import com.tngtech.archunit.core.domain.JavaMethodCall;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

final class LockOrderRule {

  private LockOrderRule() {}

  static List<String> violations(JavaClasses tests) {
    List<String> violations = new ArrayList<>();
    for (TestCallers.TopLevel top : TestCallers.topLevel(tests)) {
      List<TestCallers.Statement> statements =
          TestCallers.statements(TestCallers.SOURCE_FILE.apply(top.type()));
      top.members().stream()
          .flatMap(member -> member.getCodeUnits().stream())
          .forEach(unit -> check(unit, statements, violations));
    }
    return violations;
  }

  private static void check(
      JavaCodeUnit unit, List<TestCallers.Statement> statements, List<String> violations) {
    List<JavaMethodCall> calls =
        unit.getMethodCallsFromSelf().stream()
            .sorted(Comparator.comparingInt(JavaMethodCall::getLineNumber))
            .toList();
    List<TestCallers.Statement> verified =
        statements.stream()
            .filter(s ->
                calls.stream()
                    .anyMatch(call -> isInOrderVerify(call) && s.contains(call.getLineNumber())))
            .toList();
    List<JavaMethodCall> locked = new ArrayList<>();
    for (JavaMethodCall call : calls) {
      if (call.getName().equals("inOrder")) {
        locked.clear();
        continue;
      }
      if (!LockOrderCoverageRule.LOCK_METHOD.matcher(call.getName()).matches()
          || verified.stream().noneMatch(s -> s.contains(call.getLineNumber()))) {
        continue;
      }
      LockTable table = LockTable.of(call).orElse(null);
      if (table == null) {
        violations.add(describe(unit, call) + ": LockTable에 테이블이 없는 잠금");
        continue;
      }
      locked.stream()
          .filter(earlier -> !table.mayFollow(LockTable.of(earlier).orElseThrow()))
          .findFirst()
          .ifPresent(earlier ->
              violations.add(
                  "%s: %s 다음에 %s"
                      .formatted(
                          describe(unit, call), LockTable.of(earlier).orElseThrow(), table)));
      locked.add(call);
    }
  }

  private static boolean isInOrderVerify(JavaMethodCall call) {
    return call.getTargetOwner().getName().equals("org.mockito.InOrder")
        && call.getName().equals("verify");
  }

  private static String describe(JavaCodeUnit unit, JavaMethodCall call) {
    return "%s.%s:%d"
        .formatted(unit.getOwner().getSimpleName(), unit.getName(), call.getLineNumber());
  }
}
