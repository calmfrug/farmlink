package com.farmlink.architecture;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaCodeUnit;
import com.tngtech.archunit.core.domain.JavaMethodCall;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

final class TestCallers {

  record TopLevel(JavaClass type, List<JavaClass> members) {

    boolean usesFixedClock() {
      return members.stream()
          .flatMap(member -> member.getMethodCallsFromSelf().stream())
          .anyMatch(call ->
              call.getTargetOwner().isEquivalentTo(Clock.class) && call.getName().equals("fixed"));
    }

    Set<String> realCallTargets() {
      return members.stream()
          .flatMap(member -> member.getCodeUnits().stream())
          .flatMap(unit -> realCalls(unit).stream())
          .map(call -> call.getTarget().getFullName())
          .collect(Collectors.toSet());
    }
  }

  private static final Set<String> MOCK_VERIFY_OR_STUB = Set.of("verify", "when", "given", "then");

  private static final Set<String> MOCKITO_OWNERS =
      Set.of(
          "org.mockito.Mockito",
          "org.mockito.BDDMockito",
          "org.mockito.InOrder",
          "org.mockito.stubbing.Stubber");

  static final Function<JavaClass, String> SOURCE_FILE =
      type -> {
        Path file =
            Path.of(
                "src/test/java",
                type.getPackageName().replace('.', '/'),
                type.getSimpleName() + ".java");
        try {
          return Files.exists(file) ? Files.readString(file) : "";
        } catch (IOException e) {
          throw new UncheckedIOException(e);
        }
      };

  private TestCallers() {}

  static Collection<TopLevel> topLevel(JavaClasses tests) {
    Map<String, TopLevel> byName = new LinkedHashMap<>();
    for (JavaClass type : tests) {
      JavaClass top = type;
      while (top.getEnclosingClass().isPresent()) {
        top = top.getEnclosingClass().get();
      }
      JavaClass outer = top;
      byName
          .computeIfAbsent(outer.getName(), name -> new TopLevel(outer, new ArrayList<>()))
          .members()
          .add(type);
    }
    return byName.values();
  }

  static List<JavaMethodCall> realCalls(JavaCodeUnit unit) {
    Set<Integer> mockLines =
        unit.getMethodCallsFromSelf().stream()
            .filter(TestCallers::isMockitoVerifyOrStub)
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
}
