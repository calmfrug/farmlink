package com.farmlink.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.fakea.mapper.LockedWriteMapper;
import com.farmlink.fakea.service.LockedWriteCaller;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class LockedWriteCallerTest {

  private static final Path MAPPERS = Path.of("src/main/resources/mapper");

  @Test
  @DisplayName("운영 코드는 매퍼의 *Locked 메서드를 같은 메서드의 앞선 줄에서 같은 매퍼의 같은 테이블 *ForUpdate 호출 뒤에만 직접 부른다")
  void realCodeLocksBeforeLockedWrite() {
    JavaClasses production =
        new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.farmlink");

    assertThat(
            LockedWriteCallerRule.violations(
                production, MapperSqlRule.lockedWriteTables(MapperSqlRule.statements(MAPPERS))))
        .isEmpty();
  }

  @Test
  @DisplayName(
      "가짜 호출자가 잠금 없이 부르거나, 잠금을 뒤에 두거나, 다른 테이블을 잠그거나, 메서드 참조로 부르거나, 확인이 없거나 앞 줄이거나 호출 둘에 확인이 하나이거나 확인이 호출 사이에 짝이 없으면 위반이고, *Locked 매퍼가 void를 돌려주면 위반이다. 허용 모양과 앞선 줄에서 같은 테이블을 잠그고 호출마다 바로 뒤에 확인하면 통과한다")
  void fakeCallerViolations() {
    JavaClasses classes =
        new ClassFileImporter().importClasses(LockedWriteMapper.class, LockedWriteCaller.class);
    String mapper = LockedWriteMapper.class.getSimpleName();
    String caller = LockedWriteCaller.class.getName();
    Map<MapperSqlRule.StatementKey, String> tables =
        Map.of(
            new MapperSqlRule.StatementKey(mapper, "findByIdsForUpdate"), "job_application",
            new MapperSqlRule.StatementKey(mapper, "findOtherForUpdate"), "job_post",
            new MapperSqlRule.StatementKey(mapper, "updateLocked"), "job_application",
            new MapperSqlRule.StatementKey(mapper, "updateTwiceLocked"), "job_application",
            new MapperSqlRule.StatementKey(mapper, "voidReturnLocked"), "job_application");

    assertThat(LockedWriteCallerRule.violations(classes, tables))
        .extracting(violation -> {
          String head = violation.substring(0, violation.indexOf(' '));
          return head.substring(0, head.lastIndexOf(':'));
        })
        .containsExactlyInAnyOrder(
            LockedWriteMapper.class.getName() + "#voidReturnLocked",
            caller + "#withoutLock",
            caller + "#lockAfterUpdate",
            caller + "#differentTableLock",
            caller + "#methodReference",
            caller + "#missingConfirm",
            caller + "#confirmBefore",
            caller + "#twoCallsOneConfirm",
            caller + "#confirmBeforeTwoCalls",
            caller + "#twoCallsThenTwoConfirms");
    assertThat(LockedWriteCallerRule.violations(classes, tables))
        .noneMatch(violation -> violation.startsWith(caller + "#allowed"));
  }

  @Test
  @DisplayName("매퍼 문의 *Locked UPDATE 테이블과 *ForUpdate FROM 테이블을 읽고 FOR UPDATE OF 별칭은 그 별칭의 테이블로 본다")
  void statementTablesUseFromAndLockOfAlias() {
    String xml =
        """
        <select id="findScheduleForUpdate" resultType="long">
          SELECT s.id FROM work_schedule s JOIN job_post j ON j.id = s.job_post_id
          WHERE s.id = #{id} FOR UPDATE OF s
        </select>
        <update id="attendLocked">
          UPDATE work_schedule FORCE INDEX (PRIMARY)
          SET attendance = 'ATTENDED'
          WHERE id IN <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
        </update>
        """;

    assertThat(
            MapperSqlRule.lockedWriteTables(
                MapperSqlRule.statements("application/ApplicationMapper.xml", xml)))
        .containsEntry(
            new MapperSqlRule.StatementKey("ApplicationMapper", "findScheduleForUpdate"),
            "work_schedule")
        .containsEntry(
            new MapperSqlRule.StatementKey("ApplicationMapper", "attendLocked"), "work_schedule");
  }

  private static final String JOINED_WRITES =
      """
      <select id="findByIdsForUpdate" resultType="long">
        SELECT id FROM %1$s FORCE INDEX (PRIMARY)
        WHERE id IN <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
        ORDER BY id FOR UPDATE
      </select>
      <delete id="deleteByIds">
        DELETE s
        FROM (VALUES <foreach collection="ids" item="id" separator=", ">ROW(#{id})</foreach>) AS t (id)
        STRAIGHT_JOIN %2$s s ON s.id = t.id
        WHERE s.attendance = 'PENDING'
      </delete>
      <update id="markByIds">
        UPDATE (VALUES <foreach collection="ids" item="id" separator=", ">ROW(#{id})</foreach>) AS t (id)
        STRAIGHT_JOIN %2$s s ON s.id = t.id
        SET s.attendance = 'ATTENDED'
        WHERE s.attendance = 'PENDING'
      </update>
      """;

  @Test
  @DisplayName(
      "VALUES 표와 조인한 DELETE·UPDATE도 별칭으로 대상 테이블을 읽어, 잠그는 테이블인데 먼저 잠그지 않으면 위반이고 잠그지 않는 테이블이면 위반이 아니다")
  void joinedWritesNeedEarlierLock() {
    JavaClasses classes =
        new ClassFileImporter().importClasses(LockedWriteMapper.class, LockedWriteCaller.class);
    String caller = LockedWriteCaller.class.getName();

    assertThat(joinedViolations(classes, "work_schedule", "work_schedule"))
        .hasSize(2)
        .anyMatch(violation -> violation.startsWith(caller + "#joinedDeleteWithoutLock"))
        .anyMatch(violation -> violation.startsWith(caller + "#joinedUpdateWithoutLock"));
    assertThat(joinedViolations(classes, "work_schedule", "notification")).isEmpty();
  }

  private static List<String> joinedViolations(
      JavaClasses classes, String lockedTable, String writtenTable) {
    return LockedWriteCallerRule.violations(
            classes,
            MapperSqlRule.lockedWriteTables(
                MapperSqlRule.statements(
                    "LockedWriteMapper.xml", JOINED_WRITES.formatted(lockedTable, writtenTable))))
        .stream()
        .filter(violation -> violation.contains("oined"))
        .toList();
  }

  @Test
  @DisplayName("운영 매퍼에서 VALUES 표와 조인해 쓰는 문 가운데 잠그는 테이블을 쓰는 것은 deletePendingByIds뿐이다")
  void realJoinedWritesOnLockedTables() {
    assertThat(MapperSqlRule.lockedWriteTables(MapperSqlRule.statements(MAPPERS)))
        .containsEntry(
            new MapperSqlRule.StatementKey("ApplicationMapper", "deletePendingByIds"),
            "work_schedule")
        .doesNotContainKeys(
            new MapperSqlRule.StatementKey("NotificationMapper", "markReadByIds"),
            new MapperSqlRule.StatementKey("NotificationMapper", "deleteByIds"),
            new MapperSqlRule.StatementKey("NotificationOutboxMapper", "deleteExpiredByIds"));
  }
}
