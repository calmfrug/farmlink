package com.farmlink.report;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.farmlink.application.service.ApplicationService;
import com.farmlink.common.code.service.CommonCodeService;
import com.farmlink.job.service.JobService;
import com.farmlink.member.domain.MemberLock;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.domain.MemberType;
import com.farmlink.member.service.MemberService;
import com.farmlink.report.domain.ReportRow;
import com.farmlink.report.domain.ReportStatus;
import com.farmlink.report.dto.ReportCreateRequest;
import com.farmlink.report.mapper.BlockMapper;
import com.farmlink.report.mapper.ReportMapper;
import com.farmlink.report.service.ReportService;
import com.farmlink.seeker.domain.SeekerPost;
import com.farmlink.seeker.service.SeekerPostService;
import com.farmlink.support.MemberLockAnswer;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.context.ApplicationEventPublisher;

class ReportPostLockOrderTest {

  private static final long REPORTER_ID = 9L;
  private static final long AUTHOR_ID = 7L;
  private static final long SEEKER_POST_ID = 4L;

  private final ReportMapper mapper = mock(ReportMapper.class);
  private final BlockMapper blockMapper = mock(BlockMapper.class);
  private final SeekerPostService seekerPostService = mock(SeekerPostService.class);
  private final MemberService memberService = mock(MemberService.class);
  private final ReportService service =
      new ReportService(
          mapper,
          blockMapper,
          mock(CommonCodeService.class),
          mock(ApplicationService.class),
          mock(JobService.class),
          seekerPostService,
          memberService,
          Clock.fixed(Instant.parse("2031-04-01T03:00:00Z"), ZoneId.of("Asia/Seoul")),
          mock(ApplicationEventPublisher.class));

  @Test
  @DisplayName(
      "[RPT-08] 구직 글 신고 접수는 신고자·대상 member FOR SHARE가 seeker_post FOR UPDATE보다 먼저이고 그 뒤에 활성 차단을 FOR SHARE로 읽는다")
  void membersAreLockedBeforeSeekerPost() {
    SeekerPost post = mock(SeekerPost.class);
    when(post.getMemberId()).thenReturn(AUTHOR_ID);
    when(post.getStatus()).thenReturn(com.farmlink.seeker.domain.SeekerPostStatus.OPEN);
    when(mapper.findMemberType(AUTHOR_ID)).thenReturn(MemberType.USER);
    when(mapper.findSeekerPostAuthorId(SEEKER_POST_ID)).thenReturn(AUTHOR_ID);
    when(seekerPostService.lockForUpdate(SEEKER_POST_ID)).thenReturn(post);
    when(memberService.lockForShare(any(), any()))
        .thenAnswer(
            MemberLockAnswer.lockedAs(
                new MemberLock(AUTHOR_ID, MemberType.USER, MemberStatus.ACTIVE),
                new MemberLock(REPORTER_ID, MemberType.USER, MemberStatus.ACTIVE)));
    when(mapper.findRowById(any()))
        .thenReturn(
            new ReportRow(
                1L,
                AUTHOR_ID,
                "김농부",
                MemberStatus.ACTIVE,
                "BAD_POST",
                "부적절한 글",
                "내용",
                null,
                null,
                null,
                SEEKER_POST_ID,
                "제목",
                ReportStatus.RECEIVED,
                null,
                LocalDateTime.of(2031, 4, 1, 12, 0),
                null));

    service.create(
        REPORTER_ID,
        new ReportCreateRequest(
            AUTHOR_ID, "BAD_POST", "부적절한 글이라 신고합니다.", null, null, SEEKER_POST_ID));

    InOrder order = inOrder(memberService, seekerPostService, blockMapper);
    order.verify(memberService).lockForShare(List.of(REPORTER_ID, AUTHOR_ID), REPORTER_ID);
    order.verify(seekerPostService).lockForUpdate(SEEKER_POST_ID);
    order.verify(blockMapper).existsActiveForShare(AUTHOR_ID, REPORTER_ID);
  }
}
