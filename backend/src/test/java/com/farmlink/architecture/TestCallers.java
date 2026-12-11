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
      List<Statement> statements = statements(SOURCE_FILE.apply(type));
      return members.stream()
          .flatMap(member -> member.getCodeUnits().stream())
          .flatMap(unit -> realCalls(unit, statements).stream())
          .map(call -> call.getTarget().getFullName())
          .collect(Collectors.toSet());
    }
  }

  record Statement(int firstLine, int lastLine) {

    boolean contains(int line) {
      return firstLine <= line && line <= lastLine;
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

  static List<JavaMethodCall> realCalls(JavaCodeUnit unit, List<Statement> statements) {
    Set<Integer> mockLines =
        unit.getMethodCallsFromSelf().stream()
            .filter(TestCallers::isMockitoVerifyOrStub)
            .map(JavaMethodCall::getLineNumber)
            .collect(Collectors.toSet());
    List<Statement> mockStatements =
        statements.stream().filter(s -> mockLines.stream().anyMatch(s::contains)).toList();
    return unit.getMethodCallsFromSelf().stream()
        .filter(call -> !mockLines.contains(call.getLineNumber()))
        .filter(call -> mockStatements.stream().noneMatch(s -> s.contains(call.getLineNumber())))
        .toList();
  }

  static List<Statement> statements(String source) {
    String code = TestSourceMethods.codeOnly(source);
    List<Statement> statements = new ArrayList<>();
    int line = 1;
    int first = 0;
    for (char c : code.toCharArray()) {
      if (c == ';' || c == '{' || c == '}') {
        if (first > 0) {
          statements.add(new Statement(first, line));
        }
        first = 0;
      } else if (first == 0 && !Character.isWhitespace(c)) {
        first = line;
      }
      if (c == '\n') {
        line++;
      }
    }
    return statements;
  }

  private static boolean isMockitoVerifyOrStub(JavaMethodCall call) {
    return MOCKITO_OWNERS.contains(call.getTargetOwner().getName())
        && MOCK_VERIFY_OR_STUB.contains(call.getName());
  }
}
