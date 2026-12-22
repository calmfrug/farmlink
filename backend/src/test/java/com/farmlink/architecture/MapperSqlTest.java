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
  @DisplayName("실제 매퍼의 묶음 잠금은 기본키 힌트나 SKIP LOCKED를 쓴다")
  void realMappersBulkLockWithHintOrSkipLocked() {
    assertThat(MapperSqlRule.bulkLocksWithoutPrimaryHint(MapperSqlRule.statements(MAPPERS)))
        .isEmpty();
  }

  @Test
  @DisplayName("힌트 없는 WHERE id IN 묶음 FOR UPDATE, 별칭의 FOR UPDATE OF, 소문자 SQL은 위반이다")
  void bulkLockWithoutPrimaryHintIsViolation() {
    String xml =
        """
        <select id="foreachLock" resultType="Job">
          SELECT id FROM job_post
          WHERE id IN
          <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
          ORDER BY id
          FOR UPDATE
        </select>
        <select id="aliasOf" resultType="long">
          SELECT j.id FROM job_post j WHERE j.id IN (1, 2) ORDER BY j.id FOR UPDATE OF j
        </select>
        <select id="lower" resultType="Job">
          select id from job_post where id in (1, 2) for update
        </select>
        """;

    List<String> violations =
        MapperSqlRule.bulkLocksWithoutPrimaryHint(MapperSqlRule.statements("Fake.xml", xml));

    assertThat(violations)
        .extracting(v -> v.substring(0, v.indexOf(':')))
        .containsExactly("Fake.xml foreachLock", "Fake.xml aliasOf", "Fake.xml lower");
    assertThat(violations).allSatisfy(v -> assertThat(v).contains("FORCE INDEX (PRIMARY)"));
  }

  @Test
  @DisplayName("기본키 힌트, SKIP LOCKED, 한 행 잠금, 잠금 없는 IN 조회, worker_id 조건은 위반이 아니다")
  void bulkLockExceptionsPass() {
    String xml =
        """
        <select id="hint" resultType="Job">
          SELECT id FROM job_post FORCE INDEX (PRIMARY) WHERE id IN (1, 2) ORDER BY id FOR UPDATE
        </select>
        <select id="aliasHint" resultType="long">
          SELECT j.id FROM job_post j FORCE INDEX (PRIMARY) WHERE j.id IN (1, 2) ORDER BY j.id FOR UPDATE OF j
        </select>
        <select id="skipLocked" resultType="Job">
          SELECT id FROM job_post WHERE id IN (1, 2) ORDER BY id FOR UPDATE SKIP LOCKED
        </select>
        <select id="oneRow" resultType="Job">
          SELECT id FROM job_post WHERE id = #{id} FOR UPDATE
        </select>
        <select id="noLock" resultType="Job">
          SELECT id FROM job_post WHERE id IN (1, 2)
        </select>
        <select id="worker" resultType="Job">
          SELECT id FROM job_post WHERE worker_id IN (1, 2) ORDER BY id FOR UPDATE
        </select>
        """;

    assertThat(MapperSqlRule.bulkLocksWithoutPrimaryHint(MapperSqlRule.statements("Fake.xml", xml)))
        .isEmpty();
  }

  @Test
  @DisplayName("실제 매퍼에서 이름이 ForUpdate로 끝나는 문은 FOR UPDATE로 잠근다")
  void realMappersForUpdateNamesLock() {
    assertThat(MapperSqlRule.forUpdateNamesWithoutLock(MapperSqlRule.statements(MAPPERS)))
        .isEmpty();
  }

  @Test
  @DisplayName("이름이 ForUpdate로 끝나는데 잠그지 않거나 FOR SHARE로 잠그면 위반이다")
  void forUpdateNameWithoutLockIsViolation() {
    String xml =
        """
        <select id="findByIdForUpdate" resultType="Job">SELECT id FROM job_post WHERE id = #{id} FOR UPDATE</select>
        <select id="findNoLockForUpdate" resultType="Job">SELECT id FROM job_post WHERE id = #{id}</select>
        <select id="findShareForUpdate" resultType="Job">SELECT id FROM job_post WHERE id = #{id} FOR SHARE</select>
        """;

    assertThat(MapperSqlRule.forUpdateNamesWithoutLock(MapperSqlRule.statements("Fake.xml", xml)))
        .extracting(v -> v.substring(0, v.indexOf(':')))
        .containsExactly("Fake.xml findNoLockForUpdate", "Fake.xml findShareForUpdate");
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
    assertThat(
            MapperSqlRule.bulkWritesOnLockedTables(MapperSqlRule.statements("Fake.xml", xml))
                .values())
        .allSatisfy(message ->
            assertThat(message)
                .contains(
                    "UPDATE 테이블 FORCE INDEX (PRIMARY) SET ... WHERE id IN <foreach>...</foreach> AND 상태 조건 하나의 *Locked 문"));
  }

  @Test
  @DisplayName(
      "잠근 테이블의 *Locked UPDATE는 FORCE INDEX (PRIMARY), WHERE id IN foreach 뒤에 상태 상수 또는 <> 파라미터 조건이 정확히 하나일 때만 통과하고, 조건 없음·둘·id·OR·다른 컬럼·힌트 없음은 위반이다")
  void lockedBulkUpdatePassAndViolations() {
    String xml =
        """
        <select id="findForUpdate" resultType="long">
          SELECT a.id FROM job_post j JOIN job_application a ON a.job_post_id = j.id WHERE j.id = #{id} FOR UPDATE
        </select>
        <update id="finishLocked">
          UPDATE job_application FORCE INDEX (PRIMARY)
          SET status = 'COMPLETED'
          WHERE id IN
          <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            AND status = 'APPLIED'
        </update>
        <update id="paramConditionLocked">
          UPDATE job_application FORCE INDEX (PRIMARY)
          SET status = 'COMPLETED'
          WHERE id IN
          <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            AND status &lt;&gt; #{expected}
        </update>
        <update id="finish">
          UPDATE job_application FORCE INDEX (PRIMARY) SET status = 'COMPLETED'
          WHERE id IN <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
        </update>
        <update id="conditionMissingLocked">
          UPDATE job_application FORCE INDEX (PRIMARY) SET status = 'COMPLETED'
          WHERE id IN <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
        </update>
        <update id="hintMissingLocked">
          UPDATE job_application SET status = 'COMPLETED'
          WHERE id IN <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            AND status = 'APPLIED'
        </update>
        <update id="twoConditionsLocked">
          UPDATE job_application FORCE INDEX (PRIMARY) SET status = 'COMPLETED'
          WHERE id IN <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            AND status = 'APPLIED' AND canceled_by = 'SYSTEM'
        </update>
        <update id="jobConditionLocked">
          UPDATE job_application FORCE INDEX (PRIMARY) SET status = 'COMPLETED'
          WHERE job_post_id IN <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            AND status = 'APPLIED'
        </update>
        <update id="orConditionLocked">
          UPDATE job_application FORCE INDEX (PRIMARY) SET status = 'COMPLETED'
          WHERE id IN <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            OR job_post_id IN <foreach collection="jobIds" item="jobId" open="(" separator="," close=")">#{jobId}</foreach>
        </update>
        <update id="idEqualsConditionLocked">
          UPDATE job_application FORCE INDEX (PRIMARY) SET status = 'COMPLETED'
          WHERE id IN <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            AND id = '1'
        </update>
        <update id="andIdConditionLocked">
          UPDATE job_application FORCE INDEX (PRIMARY) SET status = 'COMPLETED'
          WHERE id IN <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            AND id IN <foreach collection="otherIds" item="otherId" open="(" separator="," close=")">#{otherId}</foreach>
        </update>
        """;

    assertThat(MapperSqlRule.bulkWritesOnLockedTables(MapperSqlRule.statements("Fake.xml", xml)))
        .containsOnlyKeys(
            List.of(
                "Fake.xml finish",
                "Fake.xml conditionMissingLocked",
                "Fake.xml hintMissingLocked",
                "Fake.xml twoConditionsLocked",
                "Fake.xml jobConditionLocked",
                "Fake.xml orConditionLocked",
                "Fake.xml idEqualsConditionLocked",
                "Fake.xml andIdConditionLocked"));
  }
}
