package com.farmlink.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.architecture.PremiseCallerRule.Premise;
import com.farmlink.fakea.service.PremiseAllowedCaller;
import com.farmlink.fakea.service.PremiseGuardedService;
import com.farmlink.fakea.service.PremiseMethodReferenceCaller;
import com.farmlink.fakea.service.PremiseOtherCaller;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PremiseCallerTest {

  private static final String APP = "com.farmlink.application.service.ApplicationService";
  private static final String APP_MAPPER = "com.farmlink.application.mapper.ApplicationMapper";

  private static final List<Premise> ADR_029 =
      List.of(
          new Premise(
              "com.farmlink.job.service.JobService",
              "update",
              Set.of("com.farmlink.job.controller.JobController"),
              "JobService#update를 부르는 곳은 JobController뿐"),
          new Premise(
              "com.farmlink.job.service.JobService",
              "decreaseAccepted",
              Set.of(APP),
              "decreaseAccepted는 job_post 잠금 안에서만"),
          new Premise(
              "com.farmlink.job.service.JobService",
              "decreaseAcceptedByDate",
              Set.of(APP),
              "decreaseAcceptedByDate는 job_post 잠금 안에서만"),
          new Premise(
              "com.farmlink.settlement.service.SettlementService",
              "createFor",
              Set.of(APP),
              "SettlementService#createFor를 부르는 곳은 ApplicationService뿐"),
          new Premise(
              "com.farmlink.settlement.service.SettlementService",
              "createForAll",
              Set.of(APP),
              "SettlementService#createForAll을 부르는 곳은 ApplicationService뿐"),
          new Premise(APP_MAPPER, "insert", Set.of(APP), "지원 INSERT는 job_post FOR UPDATE 잠금 안에서만"),
          new Premise(APP_MAPPER, "cancel", Set.of(APP), "지원 상태 UPDATE(cancel·reject)는 잠근 서비스만"),
          new Premise(APP_MAPPER, "reject", Set.of(APP), "지원 상태 UPDATE(cancel·reject)는 잠근 서비스만"));

  @Test
  @DisplayName("ADR-029가 호출자를 한정한 메서드는 그 호출자만 부른다")
  void realCodeKeepsPremises() {
    JavaClasses production =
        new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.farmlink");

    assertThat(PremiseCallerRule.violations(production, ADR_029)).isEmpty();
  }

  @Test
  @DisplayName("허용 목록 밖의 클래스가 전제 메서드를 부르면 위반이고, 허용된 호출자와 자기 자신은 위반이 아니다")
  void otherCallerIsViolation() {
    JavaClasses classes =
        new ClassFileImporter()
            .importClasses(
                PremiseGuardedService.class, PremiseAllowedCaller.class, PremiseOtherCaller.class);
    Premise premise =
        new Premise(
            PremiseGuardedService.class.getName(),
            "guarded",
            Set.of(PremiseAllowedCaller.class.getName()),
            "가짜 전제");

    assertThat(PremiseCallerRule.violations(classes, List.of(premise)))
        .singleElement()
        .asString()
        .startsWith(PremiseOtherCaller.class.getName() + " 가 ")
        .contains("#guarded", "가짜 전제");
  }

  @Test
  @DisplayName("허용 밖 클래스가 메서드 참조로 전제 메서드를 넘겨도 위반이고, 허용된 호출자의 내부 클래스는 위반이 아니다")
  void methodReferenceIsViolation() {
    JavaClasses classes =
        new ClassFileImporter()
            .importClasses(
                PremiseGuardedService.class,
                PremiseAllowedCaller.class,
                PremiseAllowedCaller.Inner.class,
                PremiseMethodReferenceCaller.class);
    Premise premise =
        new Premise(
            PremiseGuardedService.class.getName(),
            "guarded",
            Set.of(PremiseAllowedCaller.class.getName()),
            "가짜 전제");

    assertThat(PremiseCallerRule.violations(classes, List.of(premise)))
        .singleElement()
        .asString()
        .startsWith(PremiseMethodReferenceCaller.class.getName() + " 가 ");
  }

  @Test
  @DisplayName("전제가 가리키는 메서드가 사라지면 위반이다(검사가 없는 코드를 설명하며 통과하지 않게)")
  void missingMethodIsViolation() {
    JavaClasses classes = new ClassFileImporter().importClasses(PremiseGuardedService.class);
    Premise premise =
        new Premise(PremiseGuardedService.class.getName(), "renamed", Set.of(), "가짜 전제");

    assertThat(PremiseCallerRule.violations(classes, List.of(premise)))
        .singleElement()
        .asString()
        .contains("#renamed: 메서드가 없다");
  }
}
