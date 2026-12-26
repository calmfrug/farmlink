package com.farmlink.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.fakea.service.ServiceTakingTwoLocksInOrderCaller;
import com.farmlink.fakea.service.ServiceTakingTwoLocksReversedInOrderCaller;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class LockOrderTest {

  private static final Pattern SELECT =
      Pattern.compile("<select id=\"(\\w+)\"(.*?)</select>", Pattern.DOTALL);

  @Test
  @DisplayName("모든 InOrder 테스트가 기대하는 잠금 순서는 LockTable에 적은 전체 순서를 따른다")
  void everyInOrderExpectationFollowsGlobalOrder() {
    var tests =
        new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.ONLY_INCLUDE_TESTS)
            .withImportOption(location -> !location.contains("/fakea/"))
            .importPackages("com.farmlink");

    assertThat(LockOrderRule.violations(tests))
        .as("ARCHITECTURE \"동시성\"의 잠금 순서대로 서비스와 InOrder 기대를 고치세요. 새 잠금 테이블이면 LockTable에 더하세요")
        .isEmpty();
  }

  @Test
  @DisplayName(
      "회원을 잠근 뒤 공고를 잠그는 InOrder 기대는 위반이고, 차단 확인이 회원보다 먼저여도 위반이다. 공고 다음 회원과 never()로 본 잠금은 위반이 아니다")
  void reversedExpectationIsViolation() {
    var tests =
        new ClassFileImporter().importClasses(ServiceTakingTwoLocksReversedInOrderCaller.class);

    assertThat(LockOrderRule.violations(tests))
        .hasSize(3)
        .anyMatch(v -> v.contains("Caller.reversed:") && v.endsWith("MEMBER 다음에 JOB_POST"))
        .anyMatch(v -> v.contains("Caller.reversedInOneLine:") && v.endsWith("MEMBER 다음에 JOB_POST"))
        .anyMatch(
            v -> v.contains("Caller.reversedPolicy:") && v.endsWith("MEMBER_BLOCK 다음에 MEMBER"));
  }

  @Test
  @DisplayName("LockTable에 없는 클래스의 잠금을 InOrder로 단언하면 위반이다")
  void unknownLockIsViolation() {
    var tests = new ClassFileImporter().importClasses(ServiceTakingTwoLocksInOrderCaller.class);

    assertThat(LockOrderRule.violations(tests))
        .hasSize(2)
        .allMatch(violation -> violation.endsWith("LockTable에 테이블이 없는 잠금"));
  }

  @ParameterizedTest
  @CsvSource({
    "MEMBER, MEMBER_BLOCK, true",
    "SEEKER_POST, MEMBER_BLOCK, true",
    "MEMBER_BLOCK, JOB_APPLICATION, true",
    "MEMBER_BLOCK, MEMBER, false",
    "WORK_SCHEDULE, JOB_APPLICATION, false",
    "JOB_POST, COMMON_CODE, false",
    "COMMON_CODE, MEMBER, false"
  })
  @DisplayName("차단은 회원 뒤 어디서나 잠그고 회원 앞에서는 잠그지 않으며, 공통코드는 다른 테이블과 함께 잠그지 않는다")
  void tablesOutsideChain(LockTable earlier, LockTable later, boolean allowed) {
    assertThat(later.mayFollow(earlier)).isEqualTo(allowed);
  }

  @Test
  @DisplayName("LockTable이 매퍼의 잠금 메서드마다 적은 테이블은 그 SQL이 잠그는 테이블이다")
  void lockTableMatchesMapperSql() throws IOException {
    List<String> wrong = new ArrayList<>();
    int checked = 0;
    for (Path file : mapperFiles()) {
      String mapper = file.getFileName().toString().replace(".xml", "");
      Matcher select = SELECT.matcher(Files.readString(file));
      while (select.find()) {
        String sql = select.group(2);
        if (!sql.contains("FOR UPDATE") && !sql.contains("FOR SHARE")) {
          continue;
        }
        checked++;
        boolean matches =
            LockTable.of(mapper, select.group(1))
                .filter(table -> table.name().toLowerCase().equals(lockedTable(sql)))
                .isPresent();
        if (!matches) {
          wrong.add(mapper + "." + select.group(1));
        }
      }
    }

    assertThat(checked).isPositive();
    assertThat(wrong).isEmpty();
  }

  private static String lockedTable(String sql) {
    Matcher alias = Pattern.compile("FOR (?:UPDATE|SHARE) OF (\\w+)").matcher(sql);
    Pattern table =
        alias.find()
            ? Pattern.compile("(?:FROM|JOIN)\\s+(\\w+)\\s+" + alias.group(1) + "\\b")
            : Pattern.compile("FROM\\s+(\\w+)");
    Matcher found = table.matcher(sql);
    return found.find() ? found.group(1) : "";
  }

  private static List<Path> mapperFiles() throws IOException {
    try (Stream<Path> files = Files.walk(Path.of("src/main/resources/mapper"))) {
      return files.filter(file -> file.toString().endsWith("Mapper.xml")).toList();
    }
  }
}
