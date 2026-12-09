package com.farmlink.architecture;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

final class LockSqlNamingRule {

  private static final Pattern STATEMENT =
      Pattern.compile(
          "<(select|update|insert|delete|sql)\\b[^>]*\\bid\\s*=\\s*[\"'](\\w+)[\"'][^>]*>(.*?)</\\1>",
          Pattern.DOTALL);
  private static final Pattern LOCK_SQL =
      Pattern.compile(
          "\\bFOR\\s+(UPDATE|SHARE)\\b|\\bLOCK\\s+IN\\s+SHARE\\s+MODE\\b",
          Pattern.CASE_INSENSITIVE);

  private LockSqlNamingRule() {}

  static List<String> violations(Path mapperDir) {
    List<String> found = new ArrayList<>();
    try (Stream<Path> files = Files.walk(mapperDir)) {
      for (Path file : files.filter(path -> path.toString().endsWith(".xml")).sorted().toList()) {
        found.addAll(violations(mapperDir.relativize(file).toString(), Files.readString(file)));
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return found;
  }

  static List<String> violations(String file, String xml) {
    List<String> found = new ArrayList<>();
    Matcher statement = STATEMENT.matcher(xml);
    while (statement.find()) {
      String kind = statement.group(1);
      String id = statement.group(2);
      boolean locks = LOCK_SQL.matcher(statement.group(3)).find();
      boolean named = LockOrderCoverageRule.LOCK_METHOD.matcher(id).matches();
      if (locks && kind.equals("sql")) {
        found.add(
            "%s <sql id=\"%s\">: 잠금절을 공용 조각에 두면 어느 문이 잠그는지 이름으로 알 수 없다. 잠그는 문에 직접 쓴다."
                .formatted(file, id));
      } else if (locks && !named) {
        found.add(
            "%s %s: FOR UPDATE/SHARE를 쓰는데 이름이 lock*·*ForUpdate·*ForShare가 아니다. 잠금 순서 검사(LockOrderCoverageTest)가 이 잠금을 보지 못한다."
                .formatted(file, id));
      } else if (!locks && named) {
        found.add("%s %s: 이름은 잠금인데 FOR UPDATE/SHARE가 없다. 잠그지 않는 문이면 이름을 바꾼다.".formatted(file, id));
      }
    }
    return found;
  }
}
