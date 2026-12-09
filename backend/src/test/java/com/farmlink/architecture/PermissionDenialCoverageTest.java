package com.farmlink.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.fakea.service.ServiceDelegatingDenial;
import com.farmlink.fakea.service.ServiceDelegatingDenialCaller;
import com.farmlink.fakea.service.ServiceDenying;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PermissionDenialCoverageTest {

  private static final String EDIT_DENIED =
      """
      class A {
        @Test
        void editByStrangerIsForbidden() {
          doThrow(new BusinessException(ErrorCode.FORBIDDEN)).when(denying).requireOwner(1L, 2L);

          assertThatThrownBy(() -> service.edit(1L, 2L))
              .isInstanceOfSatisfying(
                  BusinessException.class,
                  e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.FORBIDDEN));
        }
      }
      """;

  private static final String EDIT_FORBIDDEN_ONLY_IN_NAME =
      """
      class A {
        @Test
        @DisplayName("남이 수정하면 403 FORBIDDEN이다")
        void editByStranger() {
          assertThatThrownBy(() -> service.edit(1L, 2L)).isInstanceOf(BusinessException.class);
        }
      }
      """;

  private static final String EDIT_HAPPY_ONLY =
      """
      class A {
        @Test
        void editByOwner() {
          service.edit(1L, 1L);

          verify(denying).requireOwner(1L, 1L);
        }

        @Test
        void otherMethodForbidden() {
          assertThatThrownBy(() -> other.delete(1L, 2L)).hasMessageContaining("FORBIDDEN");
        }
      }
      """;

  @Test
  @DisplayName("FORBIDDEN에 닿는 서비스 public 메서드는 *ServiceTest가 권한 거부 경로를 테스트한다")
  void everyDenyingServiceMethodHasDenialTest() {
    JavaClasses production =
        new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.farmlink");
    JavaClasses tests =
        new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.ONLY_INCLUDE_TESTS)
            .importPackages("com.farmlink");

    assertThat(
            PermissionDenialCoverageRule.uncoveredMethods(
                production,
                tests,
                type -> type.getSimpleName().endsWith("ServiceTest"),
                TestCallers.SOURCE_FILE))
        .as(
            "이 메서드를 부르는 *ServiceTest에 당사자가 아닌 사용자가 호출해 ErrorCode.FORBIDDEN이 나는 테스트를 더하세요."
                + " 협력 서비스가 거부하면 그 mock이 BusinessException(FORBIDDEN)을 던지게 하고 저장이 일어나지 않았는지도 봅니다")
        .isEmpty();
  }

  @Test
  @DisplayName("다른 서비스를 거쳐 FORBIDDEN에 닿는 메서드도 대상이고, 그 메서드를 부르며 FORBIDDEN을 보는 테스트가 있으면 통과한다")
  void delegatedDenialWithTestPasses() {
    assertThat(violations(EDIT_DENIED)).isEmpty();
  }

  @Test
  @DisplayName("정상 경로만 테스트하거나, FORBIDDEN이 다른 메서드 테스트나 DisplayName에만 있으면 위반이다")
  void happyPathOnlyIsViolation() {
    assertThat(violations(EDIT_HAPPY_ONLY))
        .containsExactly(ServiceDelegatingDenial.class.getName() + ".edit(long, long)");
    assertThat(violations(EDIT_FORBIDDEN_ONLY_IN_NAME))
        .containsExactly(ServiceDelegatingDenial.class.getName() + ".edit(long, long)");
  }

  private static List<String> violations(String callerSource) {
    JavaClasses production =
        new ClassFileImporter().importClasses(ServiceDenying.class, ServiceDelegatingDenial.class);
    JavaClasses tests = new ClassFileImporter().importClasses(ServiceDelegatingDenialCaller.class);
    return PermissionDenialCoverageRule.uncoveredMethods(
            production, tests, type -> true, type -> callerSource)
        .stream()
        .filter(name -> name.startsWith(ServiceDelegatingDenial.class.getName()))
        .toList();
  }
}
