package com.farmlink.architecture;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaCodeUnit;
import com.tngtech.archunit.core.domain.JavaMethod;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

final class LockProbeCoverageRule {

  static final String PROBE = "com.farmlink.support.LockProbe";

  private LockProbeCoverageRule() {}

  static List<String> unprobedLocks(JavaClasses production, JavaClasses tests) {
    Map<String, JavaCodeUnit> units =
        production.stream()
            .flatMap(type -> type.getCodeUnits().stream())
            .collect(Collectors.toMap(JavaCodeUnit::getFullName, Function.identity(), (a, b) -> a));
    Set<String> probed = new HashSet<>();
    for (TestCallers.TopLevel top : TestCallers.topLevel(tests)) {
      List<TestCallers.Statement> statements =
          TestCallers.statements(TestCallers.SOURCE_FILE.apply(top.type()));
      top.members().stream()
          .flatMap(member -> member.getCodeUnits().stream())
          .filter(LockProbeCoverageRule::callsProbe)
          .flatMap(unit -> TestCallers.realCalls(unit, statements).stream())
          .forEach(call -> reach(call.getTarget().getFullName(), units, new HashSet<>(), probed));
    }
    return production.stream()
        .filter(JavaClass::isInterface)
        .filter(type -> type.getPackageName().endsWith(".mapper"))
        .flatMap(type -> type.getMethods().stream())
        .filter(method -> LockOrderCoverageRule.LOCK_METHOD.matcher(method.getName()).matches())
        .map(JavaMethod::getFullName)
        .filter(name -> !probed.contains(name))
        .sorted()
        .toList();
  }

  private static boolean callsProbe(JavaCodeUnit unit) {
    return unit.getMethodCallsFromSelf().stream()
        .anyMatch(call -> call.getTargetOwner().getName().equals(PROBE));
  }

  private static void reach(
      String target, Map<String, JavaCodeUnit> units, Set<String> visited, Set<String> probed) {
    if (!visited.add(target)) {
      return;
    }
    probed.add(target);
    JavaCodeUnit unit = units.get(target);
    if (unit != null) {
      unit.getMethodCallsFromSelf()
          .forEach(call -> reach(call.getTarget().getFullName(), units, visited, probed));
    }
  }
}
