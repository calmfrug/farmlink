package com.farmlink.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.fakea.service.UncheckedLockCaller;
import com.farmlink.fakea.service.UncheckedLockService;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class UncheckedLockCallerTest {

  private static final String APP = "com.farmlink.application.service.ApplicationService";

  private static final Set<String> ADR_033 =
      Set.of(
          APP + "#cancel",
          APP + "#cancelAllByJob",
          APP + "#checkAttendance",
          APP + "#autoAttend",
          APP + "#dispute",
          APP + "#resolveDispute");

  @Test
  @DisplayName("상태를 보지 않는 회원 잠금은 ADR-033이 이름을 적은 경로만 부른다")
  void realCodeCallsUncheckedLockOnlyFromAdrPaths() {
    JavaClasses production =
        new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.farmlink");

    assertThat(
            UncheckedLockCallerRule.violations(
                production, "com.farmlink.member.service.MemberService", "lockForShare", ADR_033))
        .isEmpty();
  }

  @Test
  @DisplayName("허용 목록 밖 메서드가 인자 하나짜리 잠금을 부르면 위반이고, 두 인자 잠금과 허용된 메서드는 위반이 아니다")
  void otherMethodCallingUncheckedLockIsViolation() {
    JavaClasses classes =
        new ClassFileImporter()
            .importClasses(UncheckedLockService.class, UncheckedLockCaller.class);
    String caller = UncheckedLockCaller.class.getName();

    assertThat(
            UncheckedLockCallerRule.violations(
                classes, UncheckedLockService.class.getName(), "lock", Set.of(caller + "#allowed")))
        .singleElement()
        .asString()
        .startsWith(caller + "#notAllowed ");
  }
}
