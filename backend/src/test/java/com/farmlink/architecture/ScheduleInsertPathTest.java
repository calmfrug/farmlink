package com.farmlink.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.application.mapper.ApplicationMapper;
import com.farmlink.fakea.service.PremiseAllowedCaller;
import com.farmlink.fakea.service.PremiseGuardedService;
import com.farmlink.fakea.service.PremiseMethodReferenceCaller;
import com.tngtech.archunit.core.domain.JavaAccess;
import com.tngtech.archunit.core.domain.JavaClass;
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
import java.util.stream.Collectors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ScheduleInsertPathTest {

  private static final String NEW_PATH =
      "근무를 넣는 경로가 바뀌었습니다. 근무를 넣기 전에 작업자의 member를 잠그는지 확인하고(ARCHITECTURE \"동시성\")"
          + " 잠금 순서를 InOrder 테스트로 단언한 뒤 이 목록을 고치세요";
  private static final Pattern INSERT_SCHEDULE =
      Pattern.compile("\\bINTO\\s+work_schedule\\b", Pattern.CASE_INSENSITIVE);

  private static final Set<String> MEMBER_LOCKING =
      Set.of(
          "ApplicationService.accept(Long, Long)",
          "ApplicationService.cancel(Long, Long, String)",
          "JobOfferService.accept(Long, Long)");

  @Test
  @DisplayName("근무를 넣는 경로는 회원을 먼저 잠그는 것을 확인한 수락, 제안 수락, 자동 승계뿐이다")
  void onlyKnownPathsInsertSchedules() {
    JavaClasses production =
        new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.farmlink");

    assertThat(callsUpTo(MEMBER_LOCKING, production, ApplicationMapper.class, "insertSchedules"))
        .as(NEW_PATH)
        .containsExactlyInAnyOrder(
            "ApplicationService.accept(Long, Long)"
                + " -> ApplicationService.confirm(Long, Long, JobPost, List, LocalDateTime)",
            "JobOfferService.accept(Long, Long)"
                + " -> ApplicationService.acceptOffered(JobPost, Long, List, LocalDateTime)",
            "ApplicationService.acceptOffered(JobPost, Long, List, LocalDateTime)"
                + " -> ApplicationService.confirm(Long, Long, JobPost, List, LocalDateTime)",
            "ApplicationService.confirm(Long, Long, JobPost, List, LocalDateTime)"
                + " -> ApplicationService.insertSchedules(Long, Long, List)",
            "ApplicationService.insertSchedules(Long, Long, List)"
                + " -> ApplicationMapper.insertSchedules(Long, Long, List)",
            "ApplicationService.cancel(Long, Long, String)"
                + " -> ApplicationService.cancel(Long, Long, String, boolean)",
            "ApplicationService.cancel(Long, Long, String, boolean)"
                + " -> ApplicationBackfillService.acceptWaiting(JobPost, List, List, boolean, LocalDate, LocalDateTime)",
            "ApplicationBackfillService.acceptWaiting(JobPost, List, List, boolean, LocalDate, LocalDateTime)"
                + " -> ApplicationBackfillService.acceptOne(JobPost, WaitingApplication, List, LocalDateTime)",
            "ApplicationBackfillService.acceptOne(JobPost, WaitingApplication, List, LocalDateTime)"
                + " -> ApplicationMapper.insertSchedules(Long, Long, List)");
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

    assertThat(callsUpTo(Set.of(), classes, PremiseGuardedService.class, "guarded"))
        .anyMatch(call -> call.startsWith("PremiseAllowedCaller."))
        .anyMatch(call -> call.startsWith("PremiseMethodReferenceCaller."));
  }

  private static Set<String> callsUpTo(
      Set<String> entries, JavaClasses classes, Class<?> owner, String method) {
    Set<String> calls = new TreeSet<>();
    Set<JavaCodeUnit> visited = new HashSet<>();
    Deque<JavaMethod> waiting = new ArrayDeque<>();
    classes.get(owner).getMethods().stream()
        .filter(target -> target.getName().equals(method))
        .forEach(waiting::add);
    while (!waiting.isEmpty()) {
      JavaMethod callee = waiting.remove();
      for (JavaAccess<?> access : callee.getAccessesToSelf()) {
        JavaCodeUnit caller = access.getOrigin();
        calls.add(signature(caller) + " -> " + signature(callee));
        if (caller instanceof JavaMethod next
            && !entries.contains(signature(caller))
            && visited.add(caller)) {
          waiting.add(next);
        }
      }
    }
    return calls;
  }

  private static String signature(JavaCodeUnit unit) {
    return unit.getOwner().getSimpleName()
        + "."
        + unit.getName()
        + unit.getRawParameterTypes().stream()
            .map(JavaClass::getSimpleName)
            .collect(Collectors.joining(", ", "(", ")"));
  }
}
