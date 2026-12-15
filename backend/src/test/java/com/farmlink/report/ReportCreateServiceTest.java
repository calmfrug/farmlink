package com.farmlink.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.farmlink.application.domain.ApplicationStatus;
import com.farmlink.application.dto.ApplicationParties;
import com.farmlink.application.service.ApplicationService;
import com.farmlink.common.code.service.CommonCodeService;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.job.domain.JobPost;
import com.farmlink.job.service.JobService;
import com.farmlink.member.domain.MemberLock;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.domain.MemberType;
import com.farmlink.member.service.MemberService;
import com.farmlink.report.domain.Report;
import com.farmlink.report.domain.ReportRow;
import com.farmlink.report.domain.ReportStatus;
import com.farmlink.report.dto.ReportCreateRequest;
import com.farmlink.report.dto.ReportItem;
import com.farmlink.report.mapper.BlockMapper;
import com.farmlink.report.mapper.ReportMapper;
import com.farmlink.report.service.ReportService;
import com.farmlink.seeker.service.SeekerPostService;
import com.farmlink.support.MemberLockAnswer;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;

class ReportCreateServiceTest {

  private static final long APPLICATION_ID = 3L;
  private static final long JOB_ID = 5L;
  private static final long REPORTER_ID = 9L;
  private static final long TARGET_ID = 7L;
  private static final long STRANGER_ID = 11L;
  private static final String CONTENT = "약속한 날에 나오지 않았습니다.";
  private static final LocalDateTime NOW = LocalDateTime.of(2031, 4, 1, 12, 0);
  private static final Clock CLOCK =
      Clock.fixed(Instant.parse("2031-04-01T03:00:00Z"), ZoneId.of("Asia/Seoul"));

  private final ReportMapper mapper = mock(ReportMapper.class);
  private final CommonCodeService commonCodeService = mock(CommonCodeService.class);
  private final ApplicationService applicationService = mock(ApplicationService.class);
  private final JobService jobService = mock(JobService.class);
  private final MemberService memberService = mock(MemberService.class);
  private final JobPost job = mock(JobPost.class);
  private final ReportService service =
      new ReportService(
          mapper,
          mock(BlockMapper.class),
          commonCodeService,
          applicationService,
          jobService,
          mock(SeekerPostService.class),
          memberService,
          CLOCK,
          mock(ApplicationEventPublisher.class));

  @BeforeEach
  void setUp() {
    when(mapper.findMemberType(TARGET_ID)).thenReturn(MemberType.USER);
    when(mapper.findJobPosterId(JOB_ID)).thenReturn(REPORTER_ID);
    when(job.getId()).thenReturn(JOB_ID);
    when(jobService.lockForShare(JOB_ID)).thenReturn(job);
    when(jobService.lockForUpdate(JOB_ID)).thenReturn(job);
    when(memberService.lockForShare(any(), any()))
        .thenAnswer(
            MemberLockAnswer.lockedAs(
                new MemberLock(TARGET_ID, MemberType.USER, MemberStatus.ACTIVE),
                new MemberLock(REPORTER_ID, MemberType.USER, MemberStatus.ACTIVE)));
    when(commonCodeService.findNameIncludingInactive("REPORT_REASON", "NO_SHOW")).thenReturn("노쇼");
    when(mapper.findRowById(any()))
        .thenReturn(
            new ReportRow(
                1L,
                TARGET_ID,
                "김농부",
                MemberStatus.ACTIVE,
                "NO_SHOW",
                CONTENT,
                JOB_ID,
                "사과 수확 일손",
                APPLICATION_ID,
                null,
                null,
                ReportStatus.RECEIVED,
                null,
                NOW,
                null));
  }

  @Test
  @DisplayName(
      "[RPT-01] 신고 접수는 peekParties, 공고 lockForShare, 신고자·대상 lockForShare, getParties, INSERT 순서이고 고정 시각을 저장한다")
  void locksInOrderThenInsertsAtFixedTime() {
    givenApplicationPostedBy(REPORTER_ID);

    ReportItem item = service.create(REPORTER_ID, request(JOB_ID, APPLICATION_ID));

    InOrder order = inOrder(applicationService, jobService, memberService, mapper);
    order.verify(applicationService).peekParties(APPLICATION_ID);
    order.verify(jobService).lockForShare(JOB_ID);
    order.verify(memberService).lockForShare(List.of(REPORTER_ID, TARGET_ID), REPORTER_ID);
    order.verify(applicationService).getParties(APPLICATION_ID);
    ArgumentCaptor<Report> saved = ArgumentCaptor.forClass(Report.class);
    order.verify(mapper).insert(saved.capture());
    assertThat(saved.getValue().getCreatedAt()).isEqualTo(LocalDateTime.of(2031, 4, 1, 12, 0));
    assertThat(saved.getValue().getReporterId()).isEqualTo(REPORTER_ID);
    assertThat(saved.getValue().getTargetId()).isEqualTo(TARGET_ID);
    assertThat(item.createdAt().toString()).isEqualTo("2031-04-01T12:00+09:00");
    assertThat(item.reasonName()).isEqualTo("노쇼");
  }

  @Test
  @DisplayName(
      "[RPT-08] 글 신고 접수는 job_post FOR UPDATE가 신고자·대상 member FOR SHARE보다 먼저이고 거래 신고는 lockForShare를 부른다")
  void postReportLocksJobForUpdateFirst() {
    when(mapper.findJobPosterId(JOB_ID)).thenReturn(TARGET_ID);
    when(job.getPosterId()).thenReturn(TARGET_ID);

    service.create(REPORTER_ID, request(JOB_ID, null));

    InOrder order = inOrder(jobService, memberService, mapper);
    order.verify(jobService).lockForUpdate(JOB_ID);
    order.verify(memberService).lockForShare(List.of(REPORTER_ID, TARGET_ID), REPORTER_ID);
    order.verify(mapper).insert(any());
    verify(jobService, never()).lockForShare(JOB_ID);
  }

  @Test
  @DisplayName("[RPT-08] 거래 신고는 지금처럼 공고를 lockForShare로 잠그고 lockForUpdate를 부르지 않는다")
  void tradeReportKeepsLockForShare() {
    givenApplicationPostedBy(REPORTER_ID);

    service.create(REPORTER_ID, request(JOB_ID, APPLICATION_ID));

    verify(jobService).lockForShare(JOB_ID);
    verify(jobService, never()).lockForUpdate(JOB_ID);
    verify(jobService, never()).blind(any(), any());
  }

  @Test
  @DisplayName("[RPT-01] 두 회원 사이의 거래가 아닌 지원을 지정하면 잠근 뒤 403 FORBIDDEN이고 저장하지 않는다 (판정 7)")
  void applicationOfStrangerIsForbidden() {
    givenApplicationPostedBy(STRANGER_ID);

    assertThatThrownBy(() -> service.create(REPORTER_ID, request(JOB_ID, APPLICATION_ID)))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.FORBIDDEN));

    verify(applicationService).getParties(APPLICATION_ID);
    verify(mapper, never()).insert(any());
  }

  @Test
  @DisplayName(
      "[RPT-01] 판정 뒤 잠그기 전에 공고가 지워져 lockForShare가 404면 400 INVALID_INPUT(field jobPostId)이다")
  void jobDeletedBeforeLockIsInvalidInput() {
    doThrow(new BusinessException(ErrorCode.NOT_FOUND)).when(jobService).lockForShare(JOB_ID);

    assertThatThrownBy(() -> service.create(REPORTER_ID, request(JOB_ID, null)))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> {
              assertThat(e.errorCode()).isEqualTo(ErrorCode.INVALID_INPUT);
              assertThat(e.fieldErrors()).extracting("field").containsExactly("jobPostId");
            });

    verify(mapper, never()).insert(any());
  }

  @ParameterizedTest
  @EnumSource(
      value = MemberStatus.class,
      names = {"SUSPENDED", "WITHDRAWN"})
  @DisplayName("[RPT-01] 판정 5까지 통과한 신고자가 잠그기 전에 정지·탈퇴되면 잠근 뒤 409 INVALID_STATE이고 저장하지 않는다")
  void reporterNotActiveAfterLockIsInvalidState(MemberStatus status) {
    givenApplicationPostedBy(REPORTER_ID);
    doAnswer(
            MemberLockAnswer.lockedAs(
                new MemberLock(TARGET_ID, MemberType.USER, MemberStatus.ACTIVE),
                new MemberLock(REPORTER_ID, MemberType.USER, status)))
        .when(memberService)
        .lockForShare(any(), any());

    assertThatThrownBy(() -> service.create(REPORTER_ID, request(JOB_ID, APPLICATION_ID)))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.INVALID_STATE));

    verify(mapper, never()).insert(any());
  }

  @Test
  @DisplayName("[RPT-02] 유니크 제약 위반은 409 DUPLICATE로 바꾼다")
  void duplicateKeyIsDuplicate() {
    when(job.getPosterId()).thenReturn(REPORTER_ID);
    when(mapper.existsApplicationOf(JOB_ID, TARGET_ID)).thenReturn(true);
    doThrow(new DuplicateKeyException("uk_report_reporter_active")).when(mapper).insert(any());

    assertThatThrownBy(() -> service.create(REPORTER_ID, request(JOB_ID, null)))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.DUPLICATE));
  }

  private void givenApplicationPostedBy(long posterId) {
    ApplicationParties parties =
        new ApplicationParties(
            APPLICATION_ID, posterId, TARGET_ID, JOB_ID, ApplicationStatus.APPLIED, null);
    when(job.getPosterId()).thenReturn(posterId);
    when(applicationService.peekParties(APPLICATION_ID)).thenReturn(parties);
    when(applicationService.getParties(APPLICATION_ID)).thenReturn(parties);
  }

  private static ReportCreateRequest request(Long jobPostId, Long applicationId) {
    return new ReportCreateRequest(TARGET_ID, "NO_SHOW", CONTENT, jobPostId, applicationId, null);
  }
}
