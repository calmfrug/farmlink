package com.farmlink.architecture;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaCodeUnit;
import java.util.List;
import java.util.Set;

final class UncheckedLockCallerRule {

  private UncheckedLockCallerRule() {}

  static List<String> violations(
      JavaClasses classes, String targetClass, String method, Set<String> allowedCallers) {
    if (!classes.contain(targetClass)) {
      return List.of(targetClass + ": 클래스가 없다. ADR-033 \"강제\"와 이 검사를 지금 코드에 맞춘다.");
    }
    List<JavaCodeUnit> unchecked =
        classes.get(targetClass).getMethods().stream()
            .filter(m -> m.getName().equals(method) && m.getRawParameterTypes().size() == 1)
            .map(JavaCodeUnit.class::cast)
            .toList();
    if (unchecked.isEmpty()) {
      return List.of(
          targetClass + "#" + method + "(ids): 메서드가 없다. ADR-033 \"강제\"와 이 검사를 지금 코드에 맞춘다.");
    }
    return unchecked.stream()
        .flatMap(m -> m.getAccessesToSelf().stream())
        .map(access -> access.getOrigin().getOwner().getName() + "#" + access.getOrigin().getName())
        .filter(caller -> !allowedCallers.contains(caller))
        .distinct()
        .sorted()
        .map(caller ->
            "%s 가 상태를 보지 않는 %s(ids)로 회원을 잠근다. 잠근 회원의 ACTIVE를 확인해야 하면 %s(ids, activeId)를 쓴다. 확인하지 않는 것이 맞으면 ADR-033에 그 경로와 이유를 적고 이 검사의 허용 목록에 더한다."
                .formatted(caller, method, method))
        .toList();
  }
}
