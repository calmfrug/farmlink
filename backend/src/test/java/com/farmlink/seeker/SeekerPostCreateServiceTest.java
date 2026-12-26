package com.farmlink.seeker;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.farmlink.common.code.service.CommonCodeService;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.job.domain.WageType;
import com.farmlink.member.service.MemberService;
import com.farmlink.notification.service.NotificationService;
import com.farmlink.seeker.domain.SeekerPostRow;
import com.farmlink.seeker.domain.SeekerPostStatus;
import com.farmlink.seeker.dto.SeekerPostRequest;
import com.farmlink.seeker.mapper.SeekerPostMapper;
import com.farmlink.seeker.service.SeekerPostService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.dao.DuplicateKeyException;

class SeekerPostCreateServiceTest {

  private static final long MEMBER_ID = 7L;
  private static final Clock CLOCK =
      Clock.fixed(Instant.parse("2031-03-10T03:00:00Z"), ZoneId.of("Asia/Seoul"));
  private static final LocalDate TODAY = LocalDate.of(2031, 3, 10);

  private final SeekerPostMapper mapper = mock(SeekerPostMapper.class);
  private final MemberService memberService = mock(MemberService.class);
  private final CommonCodeService commonCodeService = mock(CommonCodeService.class);
  private final SeekerPostService service =
      new SeekerPostService(
          mapper, memberService, commonCodeService, mock(NotificationService.class), CLOCK);

  @BeforeEach
  void stubDetail() {
    when(mapper.findDetailRow(any(), eq(TODAY)))
        .thenReturn(
            new SeekerPostRow(
                1L,
                "주말 사과 수확 가능해요",
                "47",
                "경북",
                null,
                null,
                120000,
                WageType.DAILY,
                null,
                TODAY.plusDays(2),
                TODAY.plusDays(2),
                1,
                SeekerPostStatus.OPEN,
                null,
                null,
                LocalDateTime.of(2031, 3, 10, 12, 0),
                MEMBER_ID,
                "김농부",
                "SPROUT",
                0,
                0,
                0,
                0,
                null));
  }

  @Test
  @DisplayName("[SEK-01] 등록은 회원 lockForShare 다음에 findOpenByMemberForUpdate로 잠근다")
  void locksMemberBeforeOpenPost() {
    service.create(MEMBER_ID, request());

    InOrder order = inOrder(memberService, mapper);
    order.verify(memberService).lockForShare(List.of(MEMBER_ID), MEMBER_ID);
    order.verify(mapper).findOpenByMemberForUpdate(MEMBER_ID);
    order.verify(mapper).insert(any());
  }

  @Test
  @DisplayName("[SEK-01] INSERT가 UNIQUE(open_key)에 걸리면 409 DUPLICATE이고 message가 API 판정 순서 5의 문구다")
  void openKeyViolationIsDuplicate() {
    doThrow(new DuplicateKeyException("uk_seeker_post_open_key")).when(mapper).insert(any());

    assertThatThrownBy(() -> service.create(MEMBER_ID, request()))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> {
              assertThat(e.errorCode()).isEqualTo(ErrorCode.DUPLICATE);
              assertThat(e.getMessage()).isEqualTo("이미 게시 중인 구직 글이 있어요. 그 글을 고치거나 마감한 뒤 새로 써 주세요.");
            });
  }

  private static SeekerPostRequest request() {
    return new SeekerPostRequest(
        "주말 사과 수확 가능해요", "47", null, 120000, WageType.DAILY, List.of(TODAY.plusDays(2)), null);
  }
}
