package com.farmlink.architecture;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaMethod;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

final class PremiseCallerRule {

  record Premise(String targetClass, String method, Set<String> allowedCallers, String adrItem) {}

  private PremiseCallerRule() {}

  static List<String> violations(JavaClasses classes, List<Premise> premises) {
    List<String> found = new ArrayList<>();
    for (Premise premise : premises) {
      if (!classes.contain(premise.targetClass())) {
        found.add(missing(premise, "클래스가 없다"));
        continue;
      }
      JavaClass target = classes.get(premise.targetClass());
      List<JavaMethod> methods =
          target.getMethods().stream()
              .filter(method -> method.getName().equals(premise.method()))
              .toList();
      if (methods.isEmpty()) {
        found.add(missing(premise, "메서드가 없다"));
      }
      methods.stream()
          .flatMap(method -> method.getAccessesToSelf().stream())
          .map(access -> access.getOriginOwner().getName())
          .filter(caller -> !ownedBy(caller, premise.targetClass()))
          .filter(caller -> premise.allowedCallers().stream().noneMatch(a -> ownedBy(caller, a)))
          .distinct()
          .sorted()
          .map(caller ->
              "%s 가 %s#%s 를 부른다. ADR-029 \"%s\" 전제가 깨졌다. 그 항목이 적은 조치를 함께 한다."
                  .formatted(caller, premise.targetClass(), premise.method(), premise.adrItem()))
          .forEach(found::add);
    }
    return found;
  }

  private static boolean ownedBy(String caller, String owner) {
    return caller.equals(owner) || caller.startsWith(owner + "$");
  }

  private static String missing(Premise premise, String what) {
    return "%s#%s: %s. ADR-029 \"%s\" 항목과 이 검사의 전제 목록을 지금 코드에 맞춘다."
        .formatted(premise.targetClass(), premise.method(), what, premise.adrItem());
  }
}
