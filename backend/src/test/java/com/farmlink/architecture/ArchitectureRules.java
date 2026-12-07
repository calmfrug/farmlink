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
import java.util.Set;

/** ARCHITECTURE "계층"의 ArchUnit 규칙. 도메인은 com.farmlink 바로 아래 패키지다. */
public final class ArchitectureRules {

  private static final String ROOT = "com.farmlink.";
  private static final Set<String> NON_DOMAIN = Set.of("common");

  private ArchitectureRules() {}

  /** Controller는 Mapper에 의존하지 않는다. */
  public static ArchRule controllerDoesNotDependOnMapper() {
    return noClasses()
        .that()
        .resideInAPackage("..controller..")
        .should()
        .dependOnClassesThat()
        .resideInAPackage("..mapper..")
        .allowEmptyShould(true);
  }

  /** Service는 다른 도메인의 Mapper에 의존하지 않는다. */
  public static ArchRule serviceDoesNotDependOnOtherDomainMapper() {
    return ArchRuleDefinition.classes()
        .that()
        .resideInAPackage("..service..")
        .should(notDependOnOtherDomainMapper())
        .allowEmptyShould(true);
  }

  /** 하위 계층은 상위 계층에 의존하지 않는다. Controller → Service → Mapper. */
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

  /** common은 다른 도메인 패키지에 의존하지 않는다. */
  public static ArchRule commonDoesNotDependOnDomains() {
    return noClasses()
        .that()
        .resideInAPackage("com.farmlink.common..")
        .should()
        .dependOnClassesThat(isDomainClass())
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
