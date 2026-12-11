package com.farmlink.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.fakea.service.ServiceRecordingTime;
import com.farmlink.fakea.service.ServiceRecordingTimeFixedClockCaller;
import com.farmlink.fakea.service.ServiceRecordingTimeMockOnlyCaller;
import com.farmlink.fakea.service.ServiceRecordingTimeMultilineMockCaller;
import com.farmlink.fakea.service.ServiceStampingTime;
import com.farmlink.fakea.service.ServiceStampingTimeFixedClockCaller;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ClockFixedCoverageTest {

  private static final String STAMP_PINNED =
      """
      class A {
        private static final LocalDateTime NOW = LocalDateTime.of(2031, 4, 1, 12, 0);

        @Test
        void stampRecordsFixedTime() {
          service.stamp();

          verify(sink).save(NOW);
        }
      }
      """;

  private static final String STAMP_LITERAL_IN_HELPER =
      """
      class A {
        @Test
        void stampRecordsFixedTime() {
          service.stamp();

          assertSaved();
        }

        private void assertSaved() {
          assertThat(saved()).isEqualTo(LocalDateTime.of(2031, 4, 1, 12, 0));
        }
      }
      """;

  private static final String STAMP_RANGE_ONLY =
      """
      class A {
        private static final LocalDateTime BEFORE = LocalDateTime.of(2000, 1, 1, 0, 0);

        @Test
        void stampRecordsTime() {
          service.stamp();

          assertThat(saved()).isAfter(BEFORE);
        }
      }
      """;

  private static final String STAMP_CAPTURED_NOT_NULL =
      """
      class A {
        @Test
        void stampSavesTime() {
          service.stamp();

          LocalDateTime saved = captor.getValue();
          assertThat(saved).isNotNull();
        }
      }
      """;

  private static final String STAMP_NOT_ASSERTED =
      """
      class A {
        private static final LocalDateTime NOW = LocalDateTime.of(2031, 4, 1, 12, 0);

        @Test
        void stampSaves() {
          service.stamp();

          verify(sink).save(any());
        }
      }
      """;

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

  @Test
  @DisplayName("여러 줄에 걸친 Mockito 검증·스텁 문장 안의 호출도 호출로 세지 않는다")
  void multilineMockCallIsViolation() {
    JavaClasses production = new ClassFileImporter().importClasses(ServiceRecordingTime.class);
    JavaClasses tests =
        new ClassFileImporter().importClasses(ServiceRecordingTimeMultilineMockCaller.class);

    assertThat(ClockFixedCoverageRule.uncoveredMethods(production, tests))
        .containsExactly(ServiceRecordingTime.class.getName() + ".record()");
  }

  @Test
  @DisplayName("문장 범위는 텍스트 블록의 줄 수를 지키고 주석·문자 리터럴 안의 ;{}로 끊기지 않는다")
  void statementLinesSkipNonCode() {
    String source =
        String.join(
            "\n",
            "String s = \"\"\"",
            "    a;",
            "    \"\"\";",
            "x(); // c",
            "y(); /* d; */",
            "char d = '{';",
            "verify(m)",
            "    .record();");

    assertThat(TestCallers.statements(source))
        .containsExactly(
            new TestCallers.Statement(1, 3),
            new TestCallers.Statement(4, 4),
            new TestCallers.Statement(5, 5),
            new TestCallers.Statement(6, 6),
            new TestCallers.Statement(7, 8));
  }

  @Test
  @DisplayName("시각을 다른 객체에 넘기는 Clock 메서드는 Clock.fixed 테스트가 그 고정 시각을 단언한다")
  void everyRecordingMethodHasFixedTimeAssertion() {
    JavaClasses production =
        new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.farmlink");
    JavaClasses tests =
        new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.ONLY_INCLUDE_TESTS)
            .importPackages("com.farmlink");

    assertThat(
            ClockFixedCoverageRule.recordingMethodsWithoutFixedTimeAssertion(
                production, tests, TestCallers.SOURCE_FILE))
        .as(
            "이 메서드를 부르는 Clock.fixed 테스트에서 기록된 시각을 고정 값으로 단언하세요."
                + " 예: verify(mapper).updateStatus(ID, OPEN, null, NOW),"
                + " assertThat(finishedAt).isEqualTo(LocalDateTime.of(2031, 4, 1, 12, 0))."
                + " isAfter·isBetween 같은 범위 단언은 Clock을 안 써도 통과하므로 세지 않습니다")
        .isEmpty();
  }

  @Test
  @DisplayName("기록 메서드를 부르는 테스트가 고정 시각 상수나 helper 안의 리터럴로 단언하면 통과하고, 시각을 판단에만 쓰는 메서드는 대상이 아니다")
  void fixedTimeAssertionPasses() {
    assertThat(recordingViolations(STAMP_PINNED)).isEmpty();
    assertThat(recordingViolations(STAMP_LITERAL_IN_HELPER)).isEmpty();
  }

  @Test
  @DisplayName("범위 단언, any(), 고정 값이 아닌 지역 변수의 isNotNull은 위반이다")
  void rangeOrAnyIsViolation() {
    String stamp = ServiceStampingTime.class.getName() + ".stamp()";

    assertThat(recordingViolations(STAMP_RANGE_ONLY)).containsExactly(stamp);
    assertThat(recordingViolations(STAMP_NOT_ASSERTED)).containsExactly(stamp);
    assertThat(recordingViolations(STAMP_CAPTURED_NOT_NULL)).containsExactly(stamp);
  }

  private static List<String> recordingViolations(String callerSource) {
    JavaClasses production = new ClassFileImporter().importClasses(ServiceStampingTime.class);
    JavaClasses tests =
        new ClassFileImporter().importClasses(ServiceStampingTimeFixedClockCaller.class);
    return ClockFixedCoverageRule.recordingMethodsWithoutFixedTimeAssertion(
        production, tests, type -> callerSource);
  }
}
