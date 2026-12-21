package com.farmlink.architecture;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.domain.JavaMethodCall;
import com.tngtech.archunit.core.domain.JavaMethodReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

final class LockedWriteCallerRule {

  private LockedWriteCallerRule() {}

  static List<String> violations(
      JavaClasses classes, Map<MapperSqlRule.StatementKey, String> tables) {
    List<String> found = new ArrayList<>();
    for (JavaClass type : classes) {
      for (JavaMethod method : type.getMethods()) {
        for (JavaMethodReference reference : method.getMethodReferencesFromSelf()) {
          JavaClass owner = reference.getTargetOwner();
          if (isLockedMapper(owner, reference.getName())) {
            found.add(
                "%s#%s:%d 가 메서드 참조로 %s.%s를 부른다. *Locked 문은 메서드 참조로 부르지 말고 같은 메서드에서 같은 테이블을 *ForUpdate로 먼저 잠근 뒤 직접 호출한다."
                    .formatted(
                        type.getName(),
                        method.getName(),
                        reference.getLineNumber(),
                        owner.getSimpleName(),
                        reference.getName()));
          }
        }
        for (JavaMethodCall call : method.getMethodCallsFromSelf()) {
          JavaClass owner = call.getTargetOwner();
          if (!isLockedMapper(owner, call.getName())) {
            continue;
          }
          String table =
              tables.get(new MapperSqlRule.StatementKey(owner.getSimpleName(), call.getName()));
          if (!lockedEarlier(method, call, owner, table, tables)) {
            found.add(
                "%s#%s:%d 가 같은 매퍼의 같은 테이블(%s)을 *ForUpdate보다 앞선 줄에서 잠그지 않고 %s.%s를 부른다. %s 테이블을 WHERE id IN (...) ORDER BY id FOR UPDATE로 먼저 잠근 뒤 *Locked 문을 부른다."
                    .formatted(
                        type.getName(),
                        method.getName(),
                        call.getLineNumber(),
                        table,
                        owner.getSimpleName(),
                        call.getName(),
                        table));
          }
        }
      }
    }
    found.sort(null);
    return found;
  }

  private static boolean lockedEarlier(
      JavaMethod method,
      JavaMethodCall lockedCall,
      JavaClass mapper,
      String table,
      Map<MapperSqlRule.StatementKey, String> tables) {
    if (table == null) {
      return false;
    }
    return method.getMethodCallsFromSelf().stream()
        .filter(other -> other.getTargetOwner().equals(mapper))
        .filter(other -> other.getName().endsWith("ForUpdate"))
        .filter(other -> other.getLineNumber() < lockedCall.getLineNumber())
        .anyMatch(other ->
            table.equals(
                tables.get(
                    new MapperSqlRule.StatementKey(mapper.getSimpleName(), other.getName()))));
  }

  private static boolean isLockedMapper(JavaClass owner, String methodName) {
    for (String part : owner.getPackageName().split("\\.")) {
      if (part.equals("mapper") && methodName.endsWith("Locked")) {
        return true;
      }
    }
    return false;
  }
}
