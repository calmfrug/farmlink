package com.farmlink.architecture;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaCodeUnit;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.domain.JavaMethodCall;
import com.tngtech.archunit.core.domain.JavaModifier;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

final class LockOrderCoverageRule {

  static final Pattern LOCK_METHOD = Pattern.compile("lock[A-Z]\\w*|\\w+ForUpdate|\\w+ForShare");

  private LockOrderCoverageRule() {}

  static List<String> uncoveredMethods(JavaClasses production, JavaClasses tests) {
    Set<String> coveredByInOrderTests = new HashSet<>();
    for (TestCallers.TopLevel top : TestCallers.topLevel(tests)) {
      List<TestCallers.Statement> statements =
          TestCallers.statements(TestCallers.SOURCE_FILE.apply(top.type()));
      top.members().stream()
          .flatMap(member -> member.getCodeUnits().stream())
          .filter(LockOrderCoverageRule::callsInOrder)
          .forEach(unit -> {
            List<JavaMethodCall> real = TestCallers.realCalls(unit, statements);
            if (verifiedLockCalls(unit, statements) >= 2) {
              real.forEach(call -> coveredByInOrderTests.add(call.getTarget().getFullName()));
            }
          });
    }
    return production.stream()
        .filter(type -> type.getPackageName().endsWith(".service"))
        .flatMap(type -> type.getMethods().stream())
        .filter(method -> method.getModifiers().contains(JavaModifier.PUBLIC))
        .filter(method -> !LOCK_METHOD.matcher(method.getName()).matches())
        .filter(method -> lockCalls(method, new HashSet<>()).size() >= 2)
        .filter(method -> !coveredByInOrderTests.contains(method.getFullName()))
        .map(JavaMethod::getFullName)
        .sorted()
        .toList();
  }

  private static boolean callsInOrder(JavaCodeUnit unit) {
    return unit.getMethodCallsFromSelf().stream()
        .anyMatch(call ->
            call.getTargetOwner().getName().equals("org.mockito.Mockito")
                && call.getName().equals("inOrder"));
  }

  private static long verifiedLockCalls(JavaCodeUnit unit, List<TestCallers.Statement> statements) {
    Set<Integer> inOrderVerifyLines =
        unit.getMethodCallsFromSelf().stream()
            .filter(call ->
                call.getTargetOwner().getName().equals("org.mockito.InOrder")
                    && call.getName().equals("verify"))
            .map(JavaMethodCall::getLineNumber)
            .collect(Collectors.toSet());
    List<TestCallers.Statement> inOrderStatements =
        statements.stream().filter(s -> inOrderVerifyLines.stream().anyMatch(s::contains)).toList();
    return unit.getMethodCallsFromSelf().stream()
        .filter(call -> LOCK_METHOD.matcher(call.getName()).matches())
        .filter(call ->
            inOrderVerifyLines.contains(call.getLineNumber())
                || inOrderStatements.stream().anyMatch(s -> s.contains(call.getLineNumber())))
        .map(call -> call.getTarget().getFullName())
        .distinct()
        .count();
  }

  private static Set<String> lockCalls(JavaCodeUnit unit, Set<JavaCodeUnit> visited) {
    Set<String> locks = new HashSet<>();
    if (!visited.add(unit)) {
      return locks;
    }
    JavaClass owner = unit.getOwner();
    for (JavaMethodCall call : unit.getMethodCallsFromSelf()) {
      if (LOCK_METHOD.matcher(call.getName()).matches()) {
        locks.add(call.getTarget().getFullName());
      } else if (call.getTargetOwner().equals(owner)) {
        call.getTarget()
            .resolveMember()
            .ifPresent(target -> locks.addAll(lockCalls(target, visited)));
      }
    }
    return locks;
  }
}
