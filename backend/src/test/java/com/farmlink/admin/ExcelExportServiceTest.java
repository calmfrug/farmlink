package com.farmlink.admin;

import static com.farmlink.admin.service.ExcelExportService.MAX_ROWS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.farmlink.admin.dto.StatsRequest;
import com.farmlink.admin.dto.StatsRow;
import com.farmlink.admin.service.AdminStatsService;
import com.farmlink.admin.service.ExcelExportService;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.member.dto.AdminMemberSearchRequest;
import com.farmlink.member.dto.MemberAdminDetail;
import com.farmlink.member.service.MemberAdminService;
import com.farmlink.settlement.dto.SettlementItem;
import com.farmlink.settlement.service.SettlementService;
import java.io.ByteArrayOutputStream;
import java.time.LocalDate;
import java.util.Collections;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ExcelExportServiceTest {

  private final MemberAdminService memberAdminService = mock(MemberAdminService.class);
  private final SettlementService settlementService = mock(SettlementService.class);
  private final AdminStatsService adminStatsService = mock(AdminStatsService.class);
  private final ExcelExportService service =
      new ExcelExportService(memberAdminService, settlementService, adminStatsService);

  @Test
  @DisplayName("회원 조회가 한도 + 1건을 돌려주면 TOO_MANY_ROWS이고 아무것도 쓰지 않는다")
  void membersOverLimitWritesNothing() {
    AdminMemberSearchRequest request = new AdminMemberSearchRequest(null, null, null, null, null);
    MemberAdminDetail member =
        new MemberAdminDetail(
            1L, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
            null, 0, null, null);
    when(memberAdminService.searchAll(any(), eq(MAX_ROWS + 1)))
        .thenReturn(Collections.nCopies(MAX_ROWS + 1, member));
    ByteArrayOutputStream out = new ByteArrayOutputStream();

    assertThatThrownBy(() -> service.exportMembers(request, out))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.TOO_MANY_ROWS));
    assertThat(out.size()).isZero();
  }

  @Test
  @DisplayName("정산 조회가 한도 + 1건을 돌려주면 TOO_MANY_ROWS이고 아무것도 쓰지 않는다")
  void settlementsOverLimitWritesNothing() {
    LocalDate day = LocalDate.of(2031, 4, 1);
    SettlementItem item = new SettlementItem(1L, 1L, null, null, null, 0, 0, 0, null, null, null);
    when(settlementService.listCreatedBetween(day, day, MAX_ROWS + 1))
        .thenReturn(Collections.nCopies(MAX_ROWS + 1, item));
    ByteArrayOutputStream out = new ByteArrayOutputStream();

    assertThatThrownBy(() -> service.exportSettlements(day, day, out))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.TOO_MANY_ROWS));
    assertThat(out.size()).isZero();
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
}
