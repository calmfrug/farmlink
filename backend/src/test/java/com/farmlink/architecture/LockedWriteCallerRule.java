package com.farmlink.architecture;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.domain.JavaMethodCall;
import com.tngtech.archunit.core.domain.JavaMethodReference;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

final class LockedWriteCallerRule {

  private LockedWriteCallerRule() {}

  static List<String> violations(
      JavaClasses classes, Map<MapperSqlRule.StatementKey, String> tables) {
    List<String> found = new ArrayList<>();
    for (JavaClass type : classes) {
      for (JavaMethod method : type.getMethods()) {
        if (isLockedWrite(type, method.getName(), tables)
            && !method.getRawReturnType().getName().equals("int")) {
          found.add(
              "%s#%s:%d 는 잠그는 테이블에 쓰는 매퍼 메서드인데 반환형이 %s다. 바뀐 행 수를 돌려주도록 int를 돌려준다."
                  .formatted(
                      type.getName(),
                      method.getName(),
                      method.getSourceCodeLocation().getLineNumber(),
                      method.getRawReturnType().getName()));
        }
        for (JavaMethodReference reference : method.getMethodReferencesFromSelf()) {
          JavaClass owner = reference.getTargetOwner();
          if (isLockedWrite(owner, reference.getName(), tables)) {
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
        List<JavaMethodCall> lockedCalls = new ArrayList<>();
        for (JavaMethodCall call : method.getMethodCallsFromSelf()) {
          JavaClass owner = call.getTargetOwner();
          if (!isLockedWrite(owner, call.getName(), tables)) {
            continue;
          }
          lockedCalls.add(call);
          String table =
              tables.get(new MapperSqlRule.StatementKey(owner.getSimpleName(), call.getName()));
          if (!lockedEarlier(method, call, owner, table, tables)) {
            found.add(
                "%s#%s:%d 가 %s 테이블을 먼저 잠그지 않고 %s.%s를 부른다. 같은 메서드의 앞선 줄에서 같은 매퍼의 *ForUpdate로 %s 테이블을 잠근 뒤 *Locked 문을 부른다."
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
        if (!lockedCalls.isEmpty()) {
          List<JavaMethodCall> confirmations =
              method.getMethodCallsFromSelf().stream()
                  .filter(call -> call.getName().equals("requireAll"))
                  .filter(call -> call.getTargetOwner().getSimpleName().equals("LockedRows"))
                  .sorted(Comparator.comparingInt(JavaMethodCall::getLineNumber))
                  .toList();
          List<JavaMethodCall> sortedLocked =
              lockedCalls.stream()
                  .sorted(Comparator.comparingInt(JavaMethodCall::getLineNumber))
                  .toList();
          for (int i = 0; i < sortedLocked.size(); i++) {
            JavaMethodCall lockedCall = sortedLocked.get(i);
            int startLine = lockedCall.getLineNumber();
            int endLine =
                i + 1 < sortedLocked.size()
                    ? sortedLocked.get(i + 1).getLineNumber()
                    : Integer.MAX_VALUE;
            boolean paired =
                confirmations.stream()
                    .anyMatch(confirmation ->
                        confirmation.getLineNumber() >= startLine
                            && confirmation.getLineNumber() < endLine);
            if (!paired) {
              found.add(
                  "%s#%s:%d 가 *Locked 호출과 다음 *Locked 호출 사이에 LockedRows.requireAll로 바뀐 행 수를 확인하지 않는다. *Locked 호출마다 그 호출 줄 이상, 다음 *Locked 호출 줄 미만에서 LockedRows.requireAll(ids, updated)를 부른다."
                      .formatted(type.getName(), method.getName(), startLine));
            }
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

  private static boolean isLockedWrite(
      JavaClass owner, String methodName, Map<MapperSqlRule.StatementKey, String> tables) {
    boolean joinedWrite =
        !methodName.endsWith("ForUpdate")
            && tables.containsKey(
                new MapperSqlRule.StatementKey(owner.getSimpleName(), methodName));
    for (String part : owner.getPackageName().split("\\.")) {
      if (part.equals("mapper") && (methodName.endsWith("Locked") || joinedWrite)) {
        return true;
      }
    }
    return false;
  }
}
