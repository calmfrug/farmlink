package com.farmlink.admin;

import static com.farmlink.admin.service.ExcelExportService.MAX_ROWS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.farmlink.admin.domain.AccessAction;
import com.farmlink.admin.dto.StatsRequest;
import com.farmlink.admin.dto.StatsRow;
import com.farmlink.admin.service.AdminAccessLogService;
import com.farmlink.admin.service.AdminStatsService;
import com.farmlink.admin.service.ExcelExportService;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.domain.MemberType;
import com.farmlink.member.dto.AdminMemberSearchRequest;
import com.farmlink.member.dto.MemberAdminDetail;
import com.farmlink.member.service.MemberAdminService;
import com.farmlink.settlement.dto.SettlementItem;
import com.farmlink.settlement.dto.SettlementParty;
import com.farmlink.settlement.service.SettlementService;
import com.farmlink.support.ExcelReader;
import java.io.ByteArrayOutputStream;
import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class ExcelExportServiceTest {

  private static final long ADMIN_ID = 1L;

  private final MemberAdminService memberAdminService = mock(MemberAdminService.class);
  private final SettlementService settlementService = mock(SettlementService.class);
  private final AdminStatsService adminStatsService = mock(AdminStatsService.class);
  private final AdminAccessLogService accessLogService = mock(AdminAccessLogService.class);
  private final ExcelExportService service =
      new ExcelExportService(
          memberAdminService,
          settlementService,
          adminStatsService,
          accessLogService,
          new TransactionTemplate(mock(PlatformTransactionManager.class)));

  @Test
  @DisplayName("회원 조회가 한도 + 1건을 돌려주면 TOO_MANY_ROWS이고 아무것도 쓰지 않으며 기록하지 않는다")
  void membersOverLimitWritesNothing() {
    AdminMemberSearchRequest request = new AdminMemberSearchRequest(null, null, null, null, null);
    MemberAdminDetail member =
        new MemberAdminDetail(
            1L, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
            null, 0, null, 0, null, null);
    when(memberAdminService.searchAll(any(), eq(MAX_ROWS + 1)))
        .thenReturn(Collections.nCopies(MAX_ROWS + 1, member));
    ByteArrayOutputStream out = new ByteArrayOutputStream();

    assertThatThrownBy(() -> service.exportMembers(request, ADMIN_ID, out))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.TOO_MANY_ROWS));
    assertThat(out.size()).isZero();
    verifyNoInteractions(accessLogService);
  }

  @Test
  @DisplayName("정산 조회가 한도 + 1건을 돌려주면 TOO_MANY_ROWS이고 아무것도 쓰지 않으며 기록하지 않는다")
  void settlementsOverLimitWritesNothing() {
    LocalDate day = LocalDate.of(2031, 4, 1);
    SettlementItem item =
        new SettlementItem(1L, 1L, null, null, null, 0, null, null, 0, 0, null, null, null);
    when(settlementService.listCreatedBetween(day, day, MAX_ROWS + 1))
        .thenReturn(Collections.nCopies(MAX_ROWS + 1, item));
    ByteArrayOutputStream out = new ByteArrayOutputStream();

    assertThatThrownBy(() -> service.exportSettlements(day, day, ADMIN_ID, out))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.TOO_MANY_ROWS));
    assertThat(out.size()).isZero();
    verifyNoInteractions(accessLogService);
  }

  @Test
  @DisplayName("통계 조회가 한도 + 1건을 돌려주면 TOO_MANY_ROWS이고 아무것도 쓰지 않는다")
  void statsOverLimitWritesNothing() {
    LocalDate day = LocalDate.of(2031, 4, 1);
    StatsRequest request = new StatsRequest(day, day, null);
    StatsRow row = new StatsRow("2031-04", "R1", null, 0, 0, 0, 0.0, 0, 0L);
    when(adminStatsService.getStats(request)).thenReturn(Collections.nCopies(MAX_ROWS + 1, row));
    ByteArrayOutputStream out = new ByteArrayOutputStream();

    assertThatThrownBy(() -> service.exportStats(request, out))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.TOO_MANY_ROWS));
    assertThat(out.size()).isZero();
  }

  @Test
  @DisplayName("[PRV-02] 회원 엑셀은 이름과 이메일을 가리고 조건과 행 수 요약으로 MEMBER_EXCEL을 기록한다")
  void memberExportMasksNameAndEmailAndRecordsSummary() throws Exception {
    AdminMemberSearchRequest request =
        new AdminMemberSearchRequest(
            " kim ", MemberStatus.SUSPENDED, "SPROUT", MemberType.USER, true);
    MemberAdminDetail member =
        new MemberAdminDetail(
            1L,
            "fam@example.com",
            "김민수",
            "010-1234-5678",
            null,
            null,
            null,
            MemberStatus.ACTIVE,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            0,
            null,
            0,
            null,
            null);
    when(memberAdminService.searchAll(any(), eq(MAX_ROWS + 1))).thenReturn(List.of(member));
    ByteArrayOutputStream out = new ByteArrayOutputStream();

    service.exportMembers(request, ADMIN_ID, out);

    List<List<String>> rows = ExcelReader.rows(out.toByteArray());
    assertThat(rows).hasSize(2);
    assertThat(rows.get(1).get(1)).isEqualTo("fa***@example.com");
    assertThat(rows.get(1).get(2)).isEqualTo("김*수");
    verify(accessLogService)
        .record(
            ADMIN_ID,
            AccessAction.MEMBER_EXCEL,
            null,
            "검색어 있음, 상태 SUSPENDED, 등급 조건 있음, 회원 유형 USER, 재설정 요청 있음, 1행");
  }

  @Test
  @DisplayName("[PRV-03] 공백뿐인 검색어와 조건이 없는 회원 엑셀 요약은 조건 없음과 행 수다")
  void blankKeywordSummaryIsNoCondition() throws Exception {
    AdminMemberSearchRequest request = new AdminMemberSearchRequest("   ", null, null, null, null);
    MemberAdminDetail member =
        new MemberAdminDetail(
            1L,
            "fam@example.com",
            "김민수",
            "010-1234-5678",
            null,
            null,
            null,
            MemberStatus.ACTIVE,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            0,
            null,
            0,
            null,
            null);
    when(memberAdminService.searchAll(any(), eq(MAX_ROWS + 1))).thenReturn(List.of(member));
    ByteArrayOutputStream out = new ByteArrayOutputStream();

    service.exportMembers(request, ADMIN_ID, out);

    verify(accessLogService).record(ADMIN_ID, AccessAction.MEMBER_EXCEL, null, "조건 없음, 1행");
  }

  @Test
  @DisplayName("[PRV-02] 정산 엑셀은 posterName과 workerName을 가리고 기간과 행 수 요약으로 SETTLEMENT_EXCEL을 기록한다")
  void settlementExportMasksNamesAndRecordsSummary() throws Exception {
    LocalDate from = LocalDate.of(2031, 4, 1);
    LocalDate to = LocalDate.of(2031, 4, 2);
    SettlementItem item =
        new SettlementItem(
            10L,
            20L,
            "사과 수확",
            new SettlementParty(1L, "김민수"),
            new SettlementParty(2L, "남궁민수"),
            120000,
            null,
            null,
            2,
            240000,
            null,
            null,
            null);
    when(settlementService.listCreatedBetween(from, to, MAX_ROWS + 1)).thenReturn(List.of(item));
    ByteArrayOutputStream out = new ByteArrayOutputStream();

    service.exportSettlements(from, to, ADMIN_ID, out);

    List<List<String>> rows = ExcelReader.rows(out.toByteArray());
    assertThat(rows).hasSize(2);
    assertThat(rows.get(1).get(4)).isEqualTo("김*수");
    assertThat(rows.get(1).get(6)).isEqualTo("남**수");
    verify(accessLogService)
        .record(ADMIN_ID, AccessAction.SETTLEMENT_EXCEL, null, "기간 2031-04-01~2031-04-02, 1행");
  }
}
