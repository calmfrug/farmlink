package com.farmlink.architecture;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaCodeUnit;
import com.tngtech.archunit.core.domain.JavaField;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.domain.JavaMethodCall;
import com.tngtech.archunit.core.domain.JavaModifier;
import java.time.Clock;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

final class ClockFixedCoverageRule {

  private static final Set<String> MOCK_VERIFY_OR_STUB = Set.of("verify", "when", "given", "then");

  private static final Set<String> MOCKITO_OWNERS =
      Set.of(
          "org.mockito.Mockito",
          "org.mockito.BDDMockito",
          "org.mockito.InOrder",
          "org.mockito.stubbing.Stubber");

  private ClockFixedCoverageRule() {}

  static List<String> uncoveredMethods(JavaClasses production, JavaClasses tests) {
    Set<String> calledFromFixedClockTests =
        tests.stream()
            .filter(ClockFixedCoverageRule::usesFixedClock)
            .flatMap(test -> test.getCodeUnits().stream())
            .flatMap(unit -> realCalls(unit).stream())
            .map(call -> call.getTarget().getFullName())
            .collect(Collectors.toSet());
    return production.stream()
        .flatMap(type -> methodsReadingClock(type).stream())
        .filter(method -> method.getModifiers().contains(JavaModifier.PUBLIC))
        .filter(method -> !calledFromFixedClockTests.contains(method.getFullName()))
        .map(JavaMethod::getFullName)
        .sorted()
        .toList();
  }

  private static List<JavaMethodCall> realCalls(JavaCodeUnit unit) {
    Set<Integer> mockLines =
        unit.getMethodCallsFromSelf().stream()
            .filter(ClockFixedCoverageRule::isMockitoVerifyOrStub)
            .map(JavaMethodCall::getLineNumber)
            .collect(Collectors.toSet());
    return unit.getMethodCallsFromSelf().stream()
        .filter(call -> !mockLines.contains(call.getLineNumber()))
        .toList();
  }

  private static boolean isMockitoVerifyOrStub(JavaMethodCall call) {
    return MOCKITO_OWNERS.contains(call.getTargetOwner().getName())
        && MOCK_VERIFY_OR_STUB.contains(call.getName());
  }

  private static boolean usesFixedClock(JavaClass test) {
    return test.getMethodCallsFromSelf().stream()
        .anyMatch(call ->
            call.getTargetOwner().isEquivalentTo(Clock.class) && call.getName().equals("fixed"));
  }

  private static Set<JavaMethod> methodsReadingClock(JavaClass type) {
    Set<String> clockFields =
        type.getFields().stream()
            .filter(field -> field.getRawType().isEquivalentTo(Clock.class))
            .map(JavaField::getName)
            .collect(Collectors.toSet());
    Set<JavaMethod> reading = new HashSet<>();
    if (clockFields.isEmpty()) {
      return reading;
    }
    for (JavaMethod method : type.getMethods()) {
      if (method.getFieldAccesses().stream()
          .anyMatch(access ->
              access.getTargetOwner().equals(type)
                  && clockFields.contains(access.getTarget().getName()))) {
        reading.add(method);
      }
    }
    boolean grew = true;
    while (grew) {
      grew = false;
      for (JavaMethod method : type.getMethods()) {
        if (!reading.contains(method) && callsAny(method, reading)) {
          reading.add(method);
          grew = true;
        }
      }
    }
    return reading;
  }

  private static boolean callsAny(JavaCodeUnit caller, Set<JavaMethod> targets) {
    Set<String> names = targets.stream().map(JavaMethod::getFullName).collect(Collectors.toSet());
    return caller.getMethodCallsFromSelf().stream()
        .anyMatch(call -> names.contains(call.getTarget().getFullName()));
  }
}
