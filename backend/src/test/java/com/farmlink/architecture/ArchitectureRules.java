package com.farmlink.architecture;

import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.Architectures.layeredArchitecture;

import com.tngtech.archunit.core.domain.Dependency;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.Set;

public final class ArchitectureRules {

  private static final String ROOT = "com.farmlink.";
  private static final Set<String> NON_DOMAIN = Set.of("common");

  private ArchitectureRules() {}

  public static ArchRule controllerDoesNotDependOnMapper() {
    return noClasses()
        .that()
        .resideInAPackage("..controller..")
        .should()
        .dependOnClassesThat()
        .resideInAPackage("..mapper..")
        .allowEmptyShould(true);
  }

  public static ArchRule serviceDoesNotDependOnOtherDomainMapper() {
    return ArchRuleDefinition.classes()
        .that()
        .resideInAPackage("..service..")
        .should(notDependOnOtherDomainMapper())
        .allowEmptyShould(true);
  }

  public static ArchRule lowerLayersDoNotDependOnUpperLayers() {
    return layeredArchitecture()
        .consideringOnlyDependenciesInLayers()
        .withOptionalLayers(true)
        .layer("Controller")
        .definedBy("..controller..")
        .layer("Service")
        .definedBy("..service..")
        .layer("Mapper")
        .definedBy("..mapper..")
        .whereLayer("Controller")
        .mayNotBeAccessedByAnyLayer()
        .whereLayer("Service")
        .mayOnlyBeAccessedByLayers("Controller")
        .whereLayer("Mapper")
        .mayOnlyBeAccessedByLayers("Service")
        .allowEmptyShould(true);
  }

  public static ArchRule commonDoesNotDependOnDomains() {
    return noClasses()
        .that()
        .resideInAPackage("com.farmlink.common..")
        .should()
        .dependOnClassesThat(isDomainClass())
        .allowEmptyShould(true);
  }

  public static ArchRule notificationDoesNotDependOnOtherDomains() {
    return noClasses()
        .that()
        .resideInAPackage("com.farmlink.notification..")
        .should()
        .dependOnClassesThat(isOtherDomainOf("notification"))
        .allowEmptyShould(true);
  }

  public static ArchRule timeIsReadFromInjectedClock() {
    return noClasses()
        .should()
        .callMethod(LocalDateTime.class, "now")
        .orShould()
        .callMethod(LocalDate.class, "now")
        .orShould()
        .callMethod(LocalTime.class, "now")
        .orShould()
        .callMethod(Instant.class, "now")
        .orShould()
        .callMethod(ZonedDateTime.class, "now")
        .orShould()
        .callMethod(OffsetDateTime.class, "now")
        .because("시각은 주입한 Clock으로 읽는다: now(clock)")
        .allowEmptyShould(true);
  }

  private static com.tngtech.archunit.base.DescribedPredicate<JavaClass> isDomainClass() {
    return com.tngtech.archunit.base.DescribedPredicate.describe(
        "reside in a domain package",
        c -> {
          String d = domainOf(c.getPackageName());
          return d != null && !NON_DOMAIN.contains(d);
        });
  }

  private static com.tngtech.archunit.base.DescribedPredicate<JavaClass> isOtherDomainOf(
      String domain) {
    return com.tngtech.archunit.base.DescribedPredicate.describe(
        "reside in a domain package other than " + domain,
        c -> {
          String d = domainOf(c.getPackageName());
          return d != null && !NON_DOMAIN.contains(d) && !d.equals(domain);
        });
  }

  private static ArchCondition<JavaClass> notDependOnOtherDomainMapper() {
    return new ArchCondition<>("not depend on a mapper of another domain") {
      @Override
      public void check(JavaClass origin, ConditionEvents events) {
        String originDomain = domainOf(origin.getPackageName());
        for (Dependency dep : origin.getDirectDependenciesFromSelf()) {
          JavaClass target = dep.getTargetClass();
          if (!resideInAPackage("..mapper..").test(target)) {
            continue;
          }
          String targetDomain = domainOf(target.getPackageName());
          if (targetDomain != null && !targetDomain.equals(originDomain)) {
            events.add(SimpleConditionEvent.violated(dep, dep.getDescription()));
          }
        }
      }
    };
  }

  private static String domainOf(String packageName) {
    if (!packageName.startsWith(ROOT)) {
      return null;
    }
    String rest = packageName.substring(ROOT.length());
    int dot = rest.indexOf('.');
    return dot < 0 ? rest : rest.substring(0, dot);
  }
}
