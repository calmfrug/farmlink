package com.farmlink.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.fakea.service.ServiceTakingTwoLocks;
import com.farmlink.fakea.service.ServiceTakingTwoLocksInOrderCaller;
import com.farmlink.fakea.service.ServiceTakingTwoLocksInOrderWithoutLocksCaller;
import com.farmlink.fakea.service.ServiceTakingTwoLocksMockOnlyInOrderCaller;
import com.farmlink.fakea.service.ServiceTakingTwoLocksPlainCaller;
import com.farmlink.fakea.service.ServiceTakingTwoLocksSameLockTwiceCaller;
import com.farmlink.fakea.service.ServiceTakingTwoLocksStubbedLocksCaller;
import com.farmlink.fakea.service.ServiceTakingTwoLocksUnorderedVerifyCaller;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class LockOrderCoverageTest {

  @Test
  @DisplayName("잠금을 둘 이상 거는 public 서비스 메서드는 InOrder로 호출 순서를 단언하는 테스트가 호출한다")
  void everyMultiLockMethodHasInOrderTest() {
    JavaClasses production =
        new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.farmlink");
    JavaClasses tests =
        new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.ONLY_INCLUDE_TESTS)
            .importPackages("com.farmlink");

    assertThat(LockOrderCoverageRule.uncoveredMethods(production, tests))
        .as("ARCHITECTURE \"경로별 잠금\" 순서를 Mockito inOrder로 단언하는 서비스 테스트를 쓰세요")
        .isEmpty();
  }

  @Test
  @DisplayName("private 헬퍼를 거쳐 잠금을 둘 이상 거는 메서드를 inOrder 없는 테스트만 부르면 위반이고, 잠금이 하나뿐인 메서드는 대상이 아니다")
  void plainCallerIsViolation() {
    JavaClasses production = new ClassFileImporter().importClasses(ServiceTakingTwoLocks.class);
    JavaClasses tests =
        new ClassFileImporter().importClasses(ServiceTakingTwoLocksPlainCaller.class);

    assertThat(LockOrderCoverageRule.uncoveredMethods(production, tests))
        .containsExactly(ServiceTakingTwoLocks.class.getName() + ".change()");
  }

  @Test
  @DisplayName("inOrder 검증 문장 안에서만 그 메서드를 부르는 테스트는 덮은 것으로 세지 않는다")
  void mockOnlyInOrderCallerIsViolation() {
    JavaClasses production = new ClassFileImporter().importClasses(ServiceTakingTwoLocks.class);
    JavaClasses tests =
        new ClassFileImporter().importClasses(ServiceTakingTwoLocksMockOnlyInOrderCaller.class);

    assertThat(LockOrderCoverageRule.uncoveredMethods(production, tests))
        .containsExactly(ServiceTakingTwoLocks.class.getName() + ".change()");
  }

  @Test
  @DisplayName("inOrder로 잠금 호출을 둘 이상 검증하지 않는 테스트는 덮은 것으로 세지 않는다")
  void inOrderWithoutLockVerificationIsViolation() {
    JavaClasses production = new ClassFileImporter().importClasses(ServiceTakingTwoLocks.class);
    JavaClasses tests =
        new ClassFileImporter().importClasses(ServiceTakingTwoLocksInOrderWithoutLocksCaller.class);

    assertThat(LockOrderCoverageRule.uncoveredMethods(production, tests))
        .containsExactly(ServiceTakingTwoLocks.class.getName() + ".change()");
  }

  @ParameterizedTest
  @ValueSource(
      classes = {
        ServiceTakingTwoLocksStubbedLocksCaller.class,
        ServiceTakingTwoLocksUnorderedVerifyCaller.class,
        ServiceTakingTwoLocksSameLockTwiceCaller.class
      })
  @DisplayName("잠금 호출을 스텁·순서 없는 verify로만 다루거나 inOrder로 같은 잠금 하나만 검증한 테스트는 덮은 것으로 세지 않는다")
  void lockCallsOutsideInOrderVerifyAreViolation(Class<?> caller) {
    JavaClasses production = new ClassFileImporter().importClasses(ServiceTakingTwoLocks.class);
    JavaClasses tests = new ClassFileImporter().importClasses(caller);

    assertThat(LockOrderCoverageRule.uncoveredMethods(production, tests))
        .containsExactly(ServiceTakingTwoLocks.class.getName() + ".change()");
  }

  @Test
  @DisplayName("같은 테스트 메서드에서 그 메서드를 실제로 부르고 inOrder로 잠금 호출 둘 이상의 순서를 검증하면 위반이 아니다")
  void inOrderCallerPasses() {
    JavaClasses production = new ClassFileImporter().importClasses(ServiceTakingTwoLocks.class);
    JavaClasses tests =
        new ClassFileImporter().importClasses(ServiceTakingTwoLocksInOrderCaller.class);

    assertThat(LockOrderCoverageRule.uncoveredMethods(production, tests)).isEmpty();
  }
}
