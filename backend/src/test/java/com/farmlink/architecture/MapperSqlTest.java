package com.farmlink.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class MapperSqlTest {

  private static final Path MAPPERS = Path.of("src/main/resources/mapper");
  private static final Path BULK_ALLOW =
      Path.of("src/test/resources/architecture/bulk-write-allow.txt");

  @Test
  @DisplayName("매퍼 XML은 SELECT *를 쓰지 않는다")
  void realMappersNameColumns() {
    assertThat(MapperSqlRule.selectStar(MapperSqlRule.statements(MAPPERS))).isEmpty();
  }

  @Test
  @DisplayName("행 단위로 잠그는 테이블의 UPDATE·DELETE는 WHERE id = #{...}로 한 행만 바꾼다")
  void realMappersWriteLockedTablesById() throws IOException {
    Map<String, String> bulk =
        MapperSqlRule.bulkWritesOnLockedTables(MapperSqlRule.statements(MAPPERS));
    Set<String> allowed =
        Files.readAllLines(BULK_ALLOW).stream()
            .filter(line -> !line.isBlank() && !line.startsWith("#"))
            .map(line -> line.split("\t")[0])
            .collect(Collectors.toSet());

    assertThat(
            bulk.entrySet().stream()
                .filter(e -> !allowed.contains(e.getKey()))
                .map(Map.Entry::getValue)
                .toList())
        .isEmpty();
    assertThat(allowed.stream().filter(name -> !bulk.containsKey(name)).sorted().toList())
        .as("이제 한 행씩 바꿉니다. %s에서 이 줄을 지우세요", BULK_ALLOW)
        .isEmpty();
  }

  @Test
  @DisplayName("SELECT *, 별칭.*, DISTINCT *, 둘째 컬럼의 별칭.*는 위반이다")
  void starIsViolation() {
    String xml =
        """
        <select id="a" resultType="Job">SELECT * FROM job_post</select>
        <select id="b" resultType="Job">select j.* FROM job_post j</select>
        <select id="c" resultType="Job">SELECT DISTINCT * FROM job_post</select>
        <insert id="d">INSERT INTO daily_stat SELECT src.id, src.* FROM (SELECT 1) src</insert>
        """;

    assertThat(MapperSqlRule.selectStar(MapperSqlRule.statements("Fake.xml", xml)))
        .extracting(v -> v.substring(0, v.indexOf(':')))
        .containsExactly("Fake.xml a", "Fake.xml b", "Fake.xml c", "Fake.xml d");
  }

  @Test
  @DisplayName("COUNT(*), 곱셈, XML 주석 안의 SELECT *는 위반이 아니다")
  void countAndCommentPass() {
    String xml =
        """
        <!-- <select id="old">SELECT * FROM job_post</select> -->
        <select id="count" resultType="long">SELECT COUNT(*) FROM job_post</select>
        <select id="pay" resultType="long">SELECT a.wage * a.days FROM job_post a</select>
        """;

    assertThat(MapperSqlRule.selectStar(MapperSqlRule.statements("Fake.xml", xml))).isEmpty();
  }

  @Test
  @DisplayName(
      "JOIN으로 잠그는 테이블도 잠금 테이블이고, 그 테이블을 조건으로 여러 행 바꾸면 위반이다. id로 한 행 바꾸거나 잠그지 않는 테이블이면 위반이 아니다")
  void bulkWriteOnLockedTableIsViolation() {
    String xml =
        """
        <select id="findForUpdate" resultType="long">
          SELECT a.id FROM job_post j JOIN job_application a ON a.job_post_id = j.id WHERE j.id = #{id} FOR UPDATE
        </select>
        <update id="cancelOfJobs">UPDATE job_application SET status = 'CANCELED' WHERE job_post_id IN (1, 2)</update>
        <delete id="deleteOfJob">DELETE FROM job_post WHERE status = 'PENDING'</delete>
        <update id="cancel">UPDATE job_application SET status = 'CANCELED' WHERE id = #{id}</update>
        <update id="touch">UPDATE member_history SET changes = NULL WHERE member_id = #{memberId}</update>
        """;

    assertThat(MapperSqlRule.bulkWritesOnLockedTables(MapperSqlRule.statements("Fake.xml", xml)))
        .containsOnlyKeys(List.of("Fake.xml cancelOfJobs", "Fake.xml deleteOfJob"));
  }
}
