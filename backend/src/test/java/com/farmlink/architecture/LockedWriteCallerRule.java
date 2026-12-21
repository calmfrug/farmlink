package com.farmlink.architecture;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.domain.JavaMethodCall;
import java.util.ArrayList;
import java.util.List;

final class LockedWriteCallerRule {

  private LockedWriteCallerRule() {}

  static List<String> violations(JavaClasses classes) {
    List<String> found = new ArrayList<>();
    for (JavaClass type : classes) {
      for (JavaMethod method : type.getMethods()) {
        for (JavaMethodCall call : method.getMethodCallsFromSelf()) {
          if (!isLockedMapperCall(call)) {
            continue;
          }
          boolean lockedEarlier =
              method.getMethodCallsFromSelf().stream()
                  .filter(other -> other.getTargetOwner().equals(call.getTargetOwner()))
                  .filter(other -> other.getName().endsWith("ForUpdate"))
                  .anyMatch(other -> other.getLineNumber() < call.getLineNumber());
          if (!lockedEarlier) {
            found.add(
                "%s#%s:%d 가 같은 매퍼의 *ForUpdate보다 앞선 줄에서 잠그지 않고 %s.%s를 부른다. id를 모아 WHERE id IN (...) ORDER BY id FOR UPDATE로 먼저 잠근 뒤 *Locked 문을 부른다."
                    .formatted(
                        type.getName(),
                        method.getName(),
                        call.getLineNumber(),
                        call.getTargetOwner().getSimpleName(),
                        call.getName()));
          }
        }
      }
    }
    found.sort(null);
    return found;
  }

  private static boolean isLockedMapperCall(JavaMethodCall call) {
    JavaClass owner = call.getTargetOwner();
    return isMapperPackage(owner.getPackageName()) && call.getName().endsWith("Locked");
  }

  private static boolean isMapperPackage(String packageName) {
    for (String part : packageName.split("\\.")) {
      if (part.equals("mapper")) {
        return true;
      }
    }
    return false;
  }
}
