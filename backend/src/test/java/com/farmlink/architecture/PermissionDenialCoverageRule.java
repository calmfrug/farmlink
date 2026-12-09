package com.farmlink.architecture;

import com.farmlink.common.exception.ErrorCode;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaCodeUnit;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.domain.JavaModifier;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

final class PermissionDenialCoverageRule {

  private static final Pattern FORBIDDEN = Pattern.compile("\\bFORBIDDEN\\b");

  private PermissionDenialCoverageRule() {}

  static List<String> uncoveredMethods(
      JavaClasses production,
      JavaClasses tests,
      Predicate<JavaClass> isServiceTest,
      Function<JavaClass, String> sourceOf) {
    Set<String> denying = denyingCodeUnits(production);
    List<TestCallers.TopLevel> serviceTests =
        TestCallers.topLevel(tests).stream().filter(t -> isServiceTest.test(t.type())).toList();
    return production.stream()
        .filter(type -> type.getPackageName().endsWith(".service"))
        .flatMap(type -> type.getMethods().stream())
        .filter(method -> method.getModifiers().contains(JavaModifier.PUBLIC))
        .filter(method -> denying.contains(method.getFullName()))
        .filter(method ->
            serviceTests.stream()
                .filter(test -> test.realCallTargets().contains(method.getFullName()))
                .noneMatch(test -> testsDenial(sourceOf.apply(test.type()), method.getName())))
        .map(JavaMethod::getFullName)
        .sorted()
        .toList();
  }

  static boolean testsDenial(String source, String calledMethod) {
    Pattern call = Pattern.compile("\\." + calledMethod + "\\(");
    List<TestSourceMethods.Method> methods = TestSourceMethods.of(source);
    return methods.stream()
        .map(method -> TestSourceMethods.withCalledHelpers(method, methods).toList())
        .anyMatch(reach ->
            reach.stream().anyMatch(m -> call.matcher(m.body()).find())
                && reach.stream()
                    .anyMatch(m -> FORBIDDEN.matcher(TestSourceMethods.codeOnly(m.body())).find()));
  }

  private static Set<String> denyingCodeUnits(JavaClasses production) {
    Set<String> denying =
        production.stream()
            .flatMap(type -> type.getCodeUnits().stream())
            .filter(PermissionDenialCoverageRule::readsForbidden)
            .map(JavaCodeUnit::getFullName)
            .collect(Collectors.toCollection(HashSet::new));
    boolean grew = true;
    while (grew) {
      grew = false;
      for (JavaClass type : production) {
        for (JavaCodeUnit unit : type.getCodeUnits()) {
          if (!denying.contains(unit.getFullName())
              && unit.getMethodCallsFromSelf().stream()
                  .anyMatch(call -> denying.contains(call.getTarget().getFullName()))) {
            denying.add(unit.getFullName());
            grew = true;
          }
        }
      }
    }
    return denying;
  }

  private static boolean readsForbidden(JavaCodeUnit unit) {
    return unit.getFieldAccesses().stream()
        .anyMatch(access ->
            access.getTargetOwner().isEquivalentTo(ErrorCode.class)
                && access.getTarget().getName().equals(ErrorCode.FORBIDDEN.name()));
  }
}
