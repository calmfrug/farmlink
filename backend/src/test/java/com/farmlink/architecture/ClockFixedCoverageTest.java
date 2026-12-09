package com.farmlink.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.fakea.service.ServiceRecordingTime;
import com.farmlink.fakea.service.ServiceRecordingTimeFixedClockCaller;
import com.farmlink.fakea.service.ServiceRecordingTimeMockOnlyCaller;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ClockFixedCoverageTest {

  @Test
  @DisplayName("Clock을 읽는 public 메서드는 Clock.fixed를 쓰는 테스트가 호출한다")
  void everyClockReadingMethodIsCalledFromFixedClockTest() {
    JavaClasses production =
        new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.farmlink");
    JavaClasses tests =
        new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.ONLY_INCLUDE_TESTS)
            .importPackages("com.farmlink");

    assertThat(ClockFixedCoverageRule.uncoveredMethods(production, tests))
        .as("실제 시각과 먼 Clock.fixed로 서비스를 직접 만들고 이 메서드를 호출해 기록된 시각이 그 값과 같은지 단언하세요")
        .isEmpty();
  }

  @Test
  @DisplayName("Clock.fixed 테스트가 호출하지 않는 Clock 사용 메서드는 위반이고, private 헬퍼를 거쳐도 잡는다")
  void uncalledMethodIsViolation() {
    JavaClasses production = new ClassFileImporter().importClasses(ServiceRecordingTime.class);
    JavaClasses tests = new ClassFileImporter().importClasses(String.class);

    assertThat(ClockFixedCoverageRule.uncoveredMethods(production, tests))
        .containsExactly(ServiceRecordingTime.class.getName() + ".record()");
  }

  @Test
  @DisplayName("Clock.fixed를 쓰는 클래스가 호출하면 위반이 아니다")
  void calledFromFixedClockTestPasses() {
    JavaClasses production = new ClassFileImporter().importClasses(ServiceRecordingTime.class);
    JavaClasses tests =
        new ClassFileImporter().importClasses(ServiceRecordingTimeFixedClockCaller.class);

    assertThat(ClockFixedCoverageRule.uncoveredMethods(production, tests)).isEmpty();
  }

  @Test
  @DisplayName(
      "Mockito 검증·스텁(verify, when, given, InOrder, doReturn().when) 안에서만 부른 메서드는 호출로 세지 않는다")
  void mockOnlyCallIsViolation() {
    JavaClasses production = new ClassFileImporter().importClasses(ServiceRecordingTime.class);
    JavaClasses tests =
        new ClassFileImporter().importClasses(ServiceRecordingTimeMockOnlyCaller.class);

    assertThat(ClockFixedCoverageRule.uncoveredMethods(production, tests))
        .containsExactly(ServiceRecordingTime.class.getName() + ".record()");
  }
}
