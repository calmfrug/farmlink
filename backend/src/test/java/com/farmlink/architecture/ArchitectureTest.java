package com.farmlink.architecture;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.farmlink.common.fake.CommonUsingDomain;
import com.farmlink.fakea.controller.ControllerUsingMapper;
import com.farmlink.fakea.mapper.MapperUsingService;
import com.farmlink.fakea.service.ServiceReadingSystemTime;
import com.farmlink.fakea.service.ServiceUsingCommonMapper;
import com.farmlink.fakea.service.ServiceUsingOtherDomainMapper;
import com.farmlink.notification.fake.NotificationUsingJob;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ArchitectureTest {

  private static final List<ArchRule> RULES =
      List.of(
          ArchitectureRules.controllerDoesNotDependOnMapper(),
          ArchitectureRules.serviceDoesNotDependOnOtherDomainMapper(),
          ArchitectureRules.lowerLayersDoNotDependOnUpperLayers(),
          ArchitectureRules.commonDoesNotDependOnDomains(),
          ArchitectureRules.notificationDoesNotDependOnOtherDomains(),
          ArchitectureRules.timeIsReadFromInjectedClock());

  @Test
  @DisplayName("실제 com.farmlink 패키지는 모든 계층 규칙을 지킨다")
  void realPackagesPass() {
    JavaClasses classes =
        new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.farmlink");

    assertThatCode(() -> RULES.forEach(rule -> rule.check(classes))).doesNotThrowAnyException();
  }

  @Test
  @DisplayName("controller가 mapper를 의존하면 위반이다")
  void controllerToMapperFails() {
    JavaClasses classes = new ClassFileImporter().importClasses(ControllerUsingMapper.class);

    assertThatThrownBy(() -> ArchitectureRules.controllerDoesNotDependOnMapper().check(classes))
        .isInstanceOf(AssertionError.class);
  }

  @Test
  @DisplayName("한 도메인 service가 다른 도메인 mapper를 의존하면 위반이다")
  void serviceToOtherDomainMapperFails() {
    JavaClasses classes =
        new ClassFileImporter().importClasses(ServiceUsingOtherDomainMapper.class);

    assertThatThrownBy(
            () -> ArchitectureRules.serviceDoesNotDependOnOtherDomainMapper().check(classes))
        .isInstanceOf(AssertionError.class);
  }

  @Test
  @DisplayName("도메인 service가 common의 mapper를 의존하면 위반이다")
  void serviceToCommonMapperFails() {
    JavaClasses classes = new ClassFileImporter().importClasses(ServiceUsingCommonMapper.class);

    assertThatThrownBy(
            () -> ArchitectureRules.serviceDoesNotDependOnOtherDomainMapper().check(classes))
        .isInstanceOf(AssertionError.class);
  }

  @Test
  @DisplayName("mapper가 service를 의존하면 위반이다")
  void mapperToServiceFails() {
    JavaClasses classes =
        new ClassFileImporter()
            .importClasses(MapperUsingService.class, com.farmlink.fakea.service.FakeAService.class);

    assertThatThrownBy(() -> ArchitectureRules.lowerLayersDoNotDependOnUpperLayers().check(classes))
        .isInstanceOf(AssertionError.class);
  }

  @Test
  @DisplayName("common이 도메인 패키지를 의존하면 위반이다")
  void commonToDomainFails() {
    JavaClasses classes = new ClassFileImporter().importClasses(CommonUsingDomain.class);

    assertThatThrownBy(() -> ArchitectureRules.commonDoesNotDependOnDomains().check(classes))
        .isInstanceOf(AssertionError.class);
  }

  @Test
  @DisplayName("인자 없는 now()로 시스템 시각을 읽으면 위반이다")
  void systemTimeFails() {
    JavaClasses classes = new ClassFileImporter().importClasses(ServiceReadingSystemTime.class);

    assertThatThrownBy(() -> ArchitectureRules.timeIsReadFromInjectedClock().check(classes))
        .isInstanceOf(AssertionError.class);
  }

  @Test
  @DisplayName("notification이 다른 도메인 패키지를 의존하면 위반이다")
  void notificationToOtherDomainFails() {
    JavaClasses classes = new ClassFileImporter().importClasses(NotificationUsingJob.class);

    assertThatThrownBy(
            () -> ArchitectureRules.notificationDoesNotDependOnOtherDomains().check(classes))
        .isInstanceOf(AssertionError.class);
  }
}
