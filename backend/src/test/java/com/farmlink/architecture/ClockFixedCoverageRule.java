package com.farmlink.architecture;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaCodeUnit;
import com.tngtech.archunit.core.domain.JavaField;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.domain.JavaModifier;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

final class ClockFixedCoverageRule {

  private static final Set<Class<?>> RECORDED_TIME_TYPES =
      Set.of(LocalDateTime.class, Instant.class, OffsetDateTime.class);

  private static final Pattern ASSERTION = Pattern.compile("\\bverify\\(|\\bassertThat\\(");
  private static final Pattern FIXED_TIME_LITERAL =
      Pattern.compile(
          "\\b(?:LocalDateTime|LocalDate|OffsetDateTime)\\.of\\(|\\b(?:Instant|LocalDateTime)\\.parse\\(");
  private static final Pattern RANGE_ASSERTION =
      Pattern.compile(
          "\\.is(?:After|Before|Between|StrictlyBetween|CloseTo|AfterOrEqualTo|BeforeOrEqualTo)\\(");
  private static final Pattern TIME_NAME =
      Pattern.compile(
          "(?:LocalDateTime|LocalDate|Instant|OffsetDateTime)\\s+(\\w+)\\s*=\\s*"
              + "(?:LocalDateTime|LocalDate|Instant|OffsetDateTime)\\.(?:of|parse)\\(");

  private ClockFixedCoverageRule() {}

  static List<String> uncoveredMethods(JavaClasses production, JavaClasses tests) {
    Set<String> calledFromFixedClockTests =
        TestCallers.topLevel(tests).stream()
            .filter(TestCallers.TopLevel::usesFixedClock)
            .flatMap(test -> test.realCallTargets().stream())
            .collect(Collectors.toSet());
    return clockReadingPublicMethods(production)
        .filter(method -> !calledFromFixedClockTests.contains(method.getFullName()))
        .map(JavaMethod::getFullName)
        .sorted()
        .toList();
  }

  static List<String> recordingMethodsWithoutFixedTimeAssertion(
      JavaClasses production, JavaClasses tests, Function<JavaClass, String> sourceOf) {
    Collection<TestCallers.TopLevel> fixedClockTests =
        TestCallers.topLevel(tests).stream().filter(TestCallers.TopLevel::usesFixedClock).toList();
    return clockReadingPublicMethods(production)
        .filter(ClockFixedCoverageRule::passesTimeOutward)
        .filter(method ->
            fixedClockTests.stream()
                .filter(test -> test.realCallTargets().contains(method.getFullName()))
                .noneMatch(test -> assertsFixedTime(sourceOf.apply(test.type()), method.getName())))
        .map(JavaMethod::getFullName)
        .sorted()
        .toList();
  }

  static boolean assertsFixedTime(String source, String calledMethod) {
    Set<String> constants = timeNames(source);
    Pattern call = Pattern.compile("\\." + calledMethod + "\\(");
    List<TestSourceMethods.Method> methods = TestSourceMethods.of(source);
    return methods.stream()
        .filter(method ->
            TestSourceMethods.withCalledHelpers(method, methods)
                .anyMatch(m -> call.matcher(m.body()).find()))
        .anyMatch(method ->
            TestSourceMethods.withCalledHelpers(method, methods)
                .anyMatch(m -> pinsTime(m.body(), constants)));
  }

  private static Set<String> timeNames(String source) {
    Set<String> names = new HashSet<>();
    Matcher m = TIME_NAME.matcher(source);
    while (m.find()) {
      names.add(m.group(1));
    }
    return names;
  }

  private static boolean pinsTime(String body, Set<String> constants) {
    for (String statement : TestSourceMethods.codeOnly(body).split(";")) {
      if (!ASSERTION.matcher(statement).find() || RANGE_ASSERTION.matcher(statement).find()) {
        continue;
      }
      if (FIXED_TIME_LITERAL.matcher(statement).find()
          || constants.stream()
              .anyMatch(c -> Pattern.compile("\\b" + c + "\\b").matcher(statement).find())) {
        return true;
      }
    }
    return false;
  }

  private static Stream<JavaMethod> clockReadingPublicMethods(JavaClasses production) {
    return production.stream()
        .flatMap(type -> methodsReadingClock(type).stream())
        .filter(method -> method.getModifiers().contains(JavaModifier.PUBLIC));
  }

  private static boolean passesTimeOutward(JavaMethod method) {
    return reachableInClass(method).stream()
        .flatMap(unit ->
            Stream.concat(
                unit.getMethodCallsFromSelf().stream().map(call -> call.getTarget()),
                unit.getConstructorCallsFromSelf().stream().map(call -> call.getTarget())))
        .filter(target -> !target.getOwner().equals(method.getOwner()))
        .filter(target -> !target.getOwner().getPackageName().startsWith("java."))
        .anyMatch(target ->
            target.getRawParameterTypes().stream()
                .anyMatch(type -> RECORDED_TIME_TYPES.stream().anyMatch(type::isEquivalentTo)));
  }

  private static Set<JavaCodeUnit> reachableInClass(JavaMethod method) {
    Set<JavaCodeUnit> reached = new HashSet<>();
    List<JavaCodeUnit> pending = new ArrayList<>(List.of(method));
    while (!pending.isEmpty()) {
      JavaCodeUnit unit = pending.remove(pending.size() - 1);
      if (!reached.add(unit)) {
        continue;
      }
      unit.getMethodCallsFromSelf().stream()
          .filter(call -> call.getTargetOwner().equals(method.getOwner()))
          .forEach(call -> call.getTarget().resolveMember().ifPresent(pending::add));
    }
    return reached;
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
