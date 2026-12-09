package com.farmlink.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class LockSqlNamingTest {

  @Test
  @DisplayName("매퍼 XML의 잠금 문은 lock*·*ForUpdate·*ForShare 이름이고, 그 이름의 문은 잠근다")
  void realMappersNameLocks() {
    assertThat(LockSqlNamingRule.violations(Path.of("src/main/resources/mapper"))).isEmpty();
  }

  @Test
  @DisplayName("잠그는데 이름이 규약 밖이면 위반이고, 규약 이름의 잠금 문은 위반이 아니다")
  void unnamedLockIsViolation() {
    String xml =
        """
        <select id="findOpenJob" resultType="Job">SELECT * FROM job_post WHERE id = #{id} FOR UPDATE</select>
        <select id="findOpenJobForUpdate" resultType="Job">SELECT * FROM job_post FOR UPDATE</select>
        """;

    assertThat(LockSqlNamingRule.violations("Fake.xml", xml))
        .singleElement()
        .asString()
        .startsWith("Fake.xml findOpenJob:")
        .contains("이름이 lock*");
  }

  @Test
  @DisplayName("작은따옴표·공백이 든 id와 LOCK IN SHARE MODE도 잠금 문으로 본다")
  void quotedIdAndLockInShareModeAreChecked() {
    String xml =
        """
        <select id = 'findMember' resultType="long">SELECT id FROM member LOCK IN SHARE MODE</select>
        """;

    assertThat(LockSqlNamingRule.violations("Fake.xml", xml))
        .singleElement()
        .asString()
        .startsWith("Fake.xml findMember:");
  }

  @Test
  @DisplayName("잠금 이름인데 잠그지 않으면 위반이고, 잠금절을 sql 조각에 두면 위반이다")
  void namedWithoutLockAndFragmentLockAreViolations() {
    String xml =
        """
        <select id="lockRows" resultType="long">SELECT id FROM member</select>
        <sql id="tail">FOR SHARE</sql>
        <select id="findAll" resultType="long">SELECT id FROM member</select>
        """;

    assertThat(LockSqlNamingRule.violations("Fake.xml", xml))
        .containsExactly(
            "Fake.xml lockRows: 이름은 잠금인데 FOR UPDATE/SHARE가 없다. 잠그지 않는 문이면 이름을 바꾼다.",
            "Fake.xml <sql id=\"tail\">: 잠금절을 공용 조각에 두면 어느 문이 잠그는지 이름으로 알 수 없다. 잠그는 문에 직접 쓴다.");
  }
}
