package com.farmlink.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.application.mapper.ApplicationMapper;
import com.farmlink.fakea.service.PremiseAllowedCaller;
import com.farmlink.fakea.service.PremiseGuardedService;
import com.farmlink.fakea.service.PremiseMethodReferenceCaller;
import com.tngtech.archunit.core.domain.JavaAccess;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaCodeUnit;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ScheduleInsertPathTest {

  private static final String NEW_PATH =
      "근무를 넣는 경로가 바뀌었습니다. 근무를 넣기 전에 작업자의 member를 잠그는지 확인하고(ARCHITECTURE \"동시성\")"
          + " 잠금 순서를 InOrder 테스트로 단언한 뒤 이 목록을 고치세요";
  private static final Pattern INSERT_SCHEDULE =
      Pattern.compile("\\bINTO\\s+work_schedule\\b", Pattern.CASE_INSENSITIVE);

  @Test
  @DisplayName("근무를 넣는 경로는 회원을 먼저 잠그는 것을 확인한 수락, 제안 수락, 자동 승계뿐이다")
  void onlyKnownPathsInsertSchedules() {
    JavaClasses production =
        new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.farmlink");

    assertThat(callersUpToController(production, ApplicationMapper.class, "insertSchedules"))
        .as(NEW_PATH)
        .containsExactlyInAnyOrder(
            "ApplicationService.accept",
            "ApplicationService.acceptOffered",
            "ApplicationService.confirm",
            "ApplicationService.insertSchedules",
            "JobOfferService.accept",
            "ApplicationService.cancel",
            "ApplicationBackfillService.acceptWaiting",
            "ApplicationBackfillService.acceptOne");
  }

  @Test
  @DisplayName("work_schedule에 행을 넣는 매퍼 문은 insertSchedules뿐이다")
  void onlyOneStatementInsertsSchedules() {
    assertThat(MapperSqlRule.statements(Path.of("src/main/resources/mapper")))
        .filteredOn(statement -> INSERT_SCHEDULE.matcher(statement.sql()).find())
        .extracting(MapperSqlRule.Statement::id)
        .as(NEW_PATH)
        .containsExactly("insertSchedules");
  }

  @Test
  @DisplayName("직접 호출과 메서드 참조로 부르는 메서드를 모두 경로로 찾는다")
  void findsCallsAndMethodReferences() {
    JavaClasses classes =
        new ClassFileImporter()
            .importClasses(
                PremiseGuardedService.class,
                PremiseAllowedCaller.class,
                PremiseMethodReferenceCaller.class);

    assertThat(callersUpToController(classes, PremiseGuardedService.class, "guarded"))
        .anyMatch(caller -> caller.startsWith("PremiseAllowedCaller."))
        .anyMatch(caller -> caller.startsWith("PremiseMethodReferenceCaller."));
  }

  private static Set<String> callersUpToController(
      JavaClasses classes, Class<?> owner, String method) {
    Set<String> callers = new TreeSet<>();
    Set<JavaCodeUnit> visited = new HashSet<>();
    Deque<JavaMethod> waiting = new ArrayDeque<>();
    classes.get(owner).getMethods().stream()
        .filter(target -> target.getName().equals(method))
        .forEach(waiting::add);
    while (!waiting.isEmpty()) {
      for (JavaAccess<?> access : waiting.remove().getAccessesToSelf()) {
        JavaCodeUnit caller = access.getOrigin();
        if (caller.getOwner().getPackageName().endsWith(".controller") || !visited.add(caller)) {
          continue;
        }
        callers.add(caller.getOwner().getSimpleName() + "." + caller.getName());
        if (caller instanceof JavaMethod next) {
          waiting.add(next);
        }
      }
    }
    return callers;
  }
}
