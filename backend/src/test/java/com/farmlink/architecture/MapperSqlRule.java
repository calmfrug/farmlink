package com.farmlink.architecture;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

final class MapperSqlRule {

  record Statement(String file, String kind, String id, String sql) {

    String name() {
      return file + " " + id;
    }
  }

  record StatementKey(String mapper, String id) {}

  private static final Pattern STATEMENT =
      Pattern.compile(
          "<(select|update|insert|delete|sql)\\b[^>]*\\bid\\s*=\\s*[\"'](\\w+)[\"'][^>]*>(.*?)</\\1>",
          Pattern.DOTALL);
  private static final Pattern XML_COMMENT = Pattern.compile("<!--.*?-->", Pattern.DOTALL);
  private static final Pattern STAR =
      Pattern.compile(
          "\\bSELECT\\s+(DISTINCT\\s+)?(\\w+\\.)?\\*|,\\s*\\w+\\.\\*", Pattern.CASE_INSENSITIVE);
  private static final Pattern LOCK =
      Pattern.compile("\\bFOR\\s+(UPDATE|SHARE)\\b", Pattern.CASE_INSENSITIVE);
  private static final Pattern READ_TABLE =
      Pattern.compile("\\b(?:FROM|JOIN)\\s+(\\w+)", Pattern.CASE_INSENSITIVE);
  private static final Pattern WRITE_TABLE =
      Pattern.compile("^\\s*(?:UPDATE|DELETE\\s+FROM)\\s+(\\w+)", Pattern.CASE_INSENSITIVE);
  private static final Pattern JOINED_WRITE =
      Pattern.compile(
          "^\\s*(?:DELETE\\s+(\\w+)\\s+FROM|UPDATE)\\s*\\(\\s*VALUES\\b", Pattern.CASE_INSENSITIVE);
  private static final Pattern JOINED_TABLE =
      Pattern.compile(
          "\\b(?:STRAIGHT_)?JOIN\\s+(\\w+)\\s+(?:AS\\s+)?(\\w+)", Pattern.CASE_INSENSITIVE);
  private static final Pattern SET_ALIAS =
      Pattern.compile("\\bSET\\s+(\\w+)\\s*\\.", Pattern.CASE_INSENSITIVE);
  private static final Pattern BY_ID =
      Pattern.compile("\\bWHERE\\s+(\\w+\\.)?id\\s*=\\s*#\\{", Pattern.CASE_INSENSITIVE);
  private static final Pattern BULK_ID_IN =
      Pattern.compile("\\bWHERE\\s+(\\w+\\.)?id\\s+IN\\b", Pattern.CASE_INSENSITIVE);
  private static final Pattern FOR_UPDATE =
      Pattern.compile("\\bFOR\\s+UPDATE\\b", Pattern.CASE_INSENSITIVE);
  private static final Pattern PRIMARY_HINT =
      Pattern.compile("\\bFORCE\\s+INDEX\\s*\\(\\s*PRIMARY\\s*\\)", Pattern.CASE_INSENSITIVE);
  private static final Pattern SKIP_LOCKED =
      Pattern.compile("\\bSKIP\\s+LOCKED\\b", Pattern.CASE_INSENSITIVE);
  private static final Pattern LOCKED_BULK_UPDATE =
      Pattern.compile(
          "^\\s*UPDATE\\s+\\w+\\s+FORCE\\s+INDEX\\s*\\(\\s*PRIMARY\\s*\\)\\s+SET\\b.*"
              + "\\bWHERE\\s+id\\s+IN\\s*<foreach\\b[^>]*>[^<]*</foreach>\\s*"
              + "AND\\s+(?!id\\b)(?:\\w+\\s*=\\s*'[^']*'|\\w+\\s*(?:<>|&lt;&gt;)\\s*#\\{\\w+\\})\\s*$",
          Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
  private static final Pattern TABLE_ALIAS =
      Pattern.compile(
          "\\b(?:FROM|JOIN)\\s+(\\w+)(?:\\s+(?:AS\\s+)?(\\w+))?", Pattern.CASE_INSENSITIVE);
  private static final Pattern FOR_UPDATE_OF =
      Pattern.compile("\\bFOR\\s+UPDATE\\s+OF\\s+(\\w+)", Pattern.CASE_INSENSITIVE);
  private static final Set<String> NOT_ALIAS =
      Set.of(
          "FORCE", "WHERE", "ORDER", "FOR", "JOIN", "LEFT", "RIGHT", "INNER", "OUTER", "ON",
          "GROUP", "HAVING", "LIMIT", "UNION", "USE", "IGNORE");

  private MapperSqlRule() {}

  static List<Statement> statements(Path mapperDir) {
    List<Statement> found = new ArrayList<>();
    try (Stream<Path> files = Files.walk(mapperDir)) {
      for (Path file : files.filter(path -> path.toString().endsWith(".xml")).sorted().toList()) {
        found.addAll(statements(mapperDir.relativize(file).toString(), Files.readString(file)));
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return found;
  }

  static List<Statement> statements(String file, String xml) {
    List<Statement> found = new ArrayList<>();
    Matcher m = STATEMENT.matcher(XML_COMMENT.matcher(xml).replaceAll(""));
    while (m.find()) {
      found.add(new Statement(file, m.group(1), m.group(2), m.group(3)));
    }
    return found;
  }

  static List<String> selectStar(List<Statement> statements) {
    return statements.stream()
        .filter(s -> STAR.matcher(s.sql()).find())
        .map(s ->
            "%s: SELECT *는 테이블에 컬럼이 늘면 결과와 INSERT ... SELECT 대상이 조용히 바뀐다. 컬럼을 이름으로 쓴다(EXISTS 안은 SELECT 1)."
                .formatted(s.name()))
        .toList();
  }

  static List<String> bulkLocksWithoutPrimaryHint(List<Statement> statements) {
    return statements.stream()
        .filter(s -> BULK_ID_IN.matcher(s.sql()).find())
        .filter(s -> FOR_UPDATE.matcher(s.sql()).find())
        .filter(s -> !PRIMARY_HINT.matcher(s.sql()).find())
        .filter(s -> !SKIP_LOCKED.matcher(s.sql()).find())
        .map(s ->
            "%s: WHERE id IN (...) 묶음 잠금에 FORCE INDEX (PRIMARY)가 없으면 목록이 테이블의 약 30~40%%를 넘을 때 기본키 전체를 훑어 대상이 아닌 행의 잠금까지 기다린다(#562). FROM 테이블 FORCE INDEX (PRIMARY) WHERE id IN (...) ORDER BY id FOR UPDATE로 쓰고 BulkLockScopeTest에 새 매퍼를 더한다."
                .formatted(s.name()))
        .toList();
  }

  static Map<StatementKey, String> lockedWriteTables(List<Statement> statements) {
    Set<String> locked = lockedTables(statements);
    Map<StatementKey, String> tables = new HashMap<>();
    for (Statement statement : statements) {
      String table = joinedWriteTable(statement);
      if (table == null) {
        table = lockedWriteTable(statement);
      } else if (!locked.contains(table)) {
        continue;
      }
      if (table != null) {
        tables.put(new StatementKey(mapperName(statement.file()), statement.id()), table);
      }
    }
    return tables;
  }

  private static Set<String> lockedTables(List<Statement> statements) {
    Set<String> locked = new HashSet<>();
    statements.stream()
        .filter(s -> LOCK.matcher(s.sql()).find())
        .forEach(s -> READ_TABLE.matcher(s.sql()).results().forEach(r -> locked.add(r.group(1))));
    return locked;
  }

  private static String joinedWriteTable(Statement statement) {
    Matcher write = JOINED_WRITE.matcher(statement.sql());
    if (!write.find()) {
      return null;
    }
    String alias = write.group(1);
    if (alias == null) {
      Matcher set = SET_ALIAS.matcher(statement.sql());
      alias = set.find() ? set.group(1) : null;
    }
    Matcher joined = JOINED_TABLE.matcher(statement.sql());
    while (joined.find()) {
      if (joined.group(2).equals(alias)) {
        return joined.group(1);
      }
    }
    throw new IllegalStateException(
        "%s: VALUES 표와 조인해 쓰는 문의 대상 테이블을 읽지 못했다. JOIN 테이블 별칭으로 쓰고, UPDATE의 SET 컬럼에 그 별칭을 붙인다."
            .formatted(statement.name()));
  }

  private static String lockedWriteTable(Statement statement) {
    if (statement.kind().equals("update") && statement.id().endsWith("Locked")) {
      Matcher table = WRITE_TABLE.matcher(statement.sql());
      return table.find() ? table.group(1) : null;
    }
    if (!statement.id().endsWith("ForUpdate")) {
      return null;
    }
    String firstFrom = null;
    Map<String, String> aliasToTable = new HashMap<>();
    Matcher matcher = TABLE_ALIAS.matcher(statement.sql());
    while (matcher.find()) {
      String table = matcher.group(1);
      if (firstFrom == null) {
        firstFrom = table;
      }
      String alias = matcher.group(2);
      if (alias != null && !NOT_ALIAS.contains(alias.toUpperCase())) {
        aliasToTable.put(alias, table);
      }
    }
    Matcher lockOf = FOR_UPDATE_OF.matcher(statement.sql());
    return lockOf.find() ? aliasToTable.get(lockOf.group(1)) : firstFrom;
  }

  private static String mapperName(String file) {
    String name = Path.of(file).getFileName().toString();
    return name.endsWith(".xml") ? name.substring(0, name.length() - 4) : name;
  }

  static List<String> forUpdateNamesWithoutLock(List<Statement> statements) {
    return statements.stream()
        .filter(s -> s.id().endsWith("ForUpdate"))
        .filter(s -> !FOR_UPDATE.matcher(s.sql()).find())
        .map(s ->
            "%s: 이름이 ForUpdate인데 FOR UPDATE가 없다. LockedWriteCallerTest는 이 이름을 보고 행을 잠갔다고 판단한다."
                .formatted(s.name()))
        .toList();
  }

  static Map<String, String> bulkWritesOnLockedTables(List<Statement> statements) {
    Set<String> locked = lockedTables(statements);
    Map<String, String> found = new TreeMap<>();
    for (Statement s : statements) {
      Matcher table = WRITE_TABLE.matcher(s.sql());
      if (table.find() && locked.contains(table.group(1)) && !BY_ID.matcher(s.sql()).find()) {
        boolean allowedLockedBulk =
            s.kind().equals("update")
                && s.id().endsWith("Locked")
                && LOCKED_BULK_UPDATE.matcher(s.sql()).find();
        if (allowedLockedBulk) {
          continue;
        }
        found.put(
            s.name(),
            "%s: %s 테이블은 행 단위로 잠그는데 이 문은 조건에 맞는 여러 행을 한 번에 바꾼다. 잠금 순서를 정할 수 없어 행 단위 잠금 경로와 교착한다(#188, #194, #205)."
                    .formatted(s.name(), table.group(1))
                + " id를 일반 SELECT로 모아 FORCE INDEX (PRIMARY), WHERE id IN (...), ORDER BY id를 쓴 *ForUpdate 한 문장으로 잠그고 상태를 다시 확인한다."
                + " 남은 id는 UPDATE 테이블 FORCE INDEX (PRIMARY) SET ... WHERE id IN <foreach>...</foreach> AND 상태 조건 하나의 *Locked 문 하나로 바꾼다(예: ApplicationService#cancelAppliedInIdOrder)."
                + " 한 행만 바꾸는 UPDATE와 DELETE는 WHERE id = #{id}로 쓴다.");
      }
    }
    return found;
  }
}
