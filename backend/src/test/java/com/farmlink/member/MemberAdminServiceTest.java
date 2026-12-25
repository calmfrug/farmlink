package com.farmlink.member;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.farmlink.admin.service.AdminAccessLogService;
import com.farmlink.common.code.service.CommonCodeService;
import com.farmlink.common.dto.PageRequest;
import com.farmlink.common.dto.PageResponse;
import com.farmlink.member.domain.Member;
import com.farmlink.member.dto.AdminMemberSearchRequest;
import com.farmlink.member.dto.MemberAdminDetail;
import com.farmlink.member.mapper.MemberHistoryMapper;
import com.farmlink.member.mapper.MemberMapper;
import com.farmlink.member.service.MemberAdminService;
import com.farmlink.member.service.MemberService;
import com.farmlink.support.PasswordAttempts;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class MemberAdminServiceTest {

  private final MemberMapper mapper = mock(MemberMapper.class);
  private final CommonCodeService commonCodeService = mock(CommonCodeService.class);
  private final MemberAdminService service =
      new MemberAdminService(
          mapper,
          mock(MemberHistoryMapper.class),
          new MemberService(
              mapper,
              mock(MemberHistoryMapper.class),
              commonCodeService,
              Clock.systemUTC(),
              List.of(),
              event -> {},
              new AdminOtpProperties(false)),
          commonCodeService,
          JsonMapper.builder().build(),
          Clock.systemUTC(),
          mock(org.springframework.context.ApplicationEventPublisher.class),
          mock(AdminAccessLogService.class),
          PasswordAttempts.limiter());

  @Test
  @DisplayName("[MEM-06] 목록의 지역 이름은 검색 결과에서 가져오고 회원마다 공통코드를 읽지 않는다")
  void searchDoesNotReadCodePerRow() {
    List<Member> members = List.of(member("46", "전남"), member("11", "서울"));
    when(mapper.search(any(), any(), any(), anyInt(), anyLong())).thenReturn(members);

    PageResponse<MemberAdminDetail> result =
        service.search(
            new AdminMemberSearchRequest(null, null, null, null, null), new PageRequest(0, 20));

    assertThat(result.content())
        .extracting(MemberAdminDetail::regionName)
        .containsExactly("전남", "서울");
    verifyNoInteractions(commonCodeService);
  }

  private static Member member(String regionCode, String regionName) {
    Member member = mock(Member.class);
    when(member.getRegionCode()).thenReturn(regionCode);
    when(member.getRegionName()).thenReturn(regionName);
    when(member.getCreatedAt()).thenReturn(LocalDateTime.of(2026, 12, 1, 9, 0));
    return member;
  }
}
