package com.farmlink.seeker;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.farmlink.application.dto.ApplicantHistory;
import com.farmlink.application.service.ApplicationService;
import com.farmlink.common.block.MemberBlockPolicy;
import com.farmlink.common.dto.PageRequest;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.job.domain.JobPost;
import com.farmlink.job.domain.JobStatus;
import com.farmlink.job.domain.WageType;
import com.farmlink.job.dto.JobView;
import com.farmlink.job.dto.Viewer;
import com.farmlink.job.service.JobService;
import com.farmlink.member.domain.MemberLock;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.domain.MemberType;
import com.farmlink.member.service.MemberService;
import com.farmlink.notification.service.NotificationService;
import com.farmlink.seeker.domain.JobOffer;
import com.farmlink.seeker.domain.JobOfferRow;
import com.farmlink.seeker.domain.OfferStatus;
import com.farmlink.seeker.domain.SeekerPost;
import com.farmlink.seeker.dto.JobOfferItem;
import com.farmlink.seeker.dto.JobOfferRequest;
import com.farmlink.seeker.mapper.JobOfferMapper;
import com.farmlink.seeker.mapper.SeekerPostMapper;
import com.farmlink.seeker.service.JobOfferService;
import com.farmlink.support.MemberLockAnswer;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.test.util.ReflectionTestUtils;

class JobOfferServiceTest {

  private static final long OFFER_ID = 4L;
  private static final long JOB_ID = 5L;
  private static final long POST_ID = 6L;
  private static final long POSTER_ID = 7L;
  private static final long WORKER_ID = 9L;
  private static final Clock CLOCK =
      Clock.fixed(Instant.parse("2031-03-10T03:00:00Z"), ZoneId.of("Asia/Seoul"));
  private static final LocalDate TODAY = LocalDate.of(2031, 3, 10);
  private static final List<LocalDate> WORK_DATES =
      List.of(LocalDate.of(2031, 3, 15), LocalDate.of(2031, 3, 16));

  private final JobOfferMapper mapper = mock(JobOfferMapper.class);
  private final SeekerPostMapper seekerPostMapper = mock(SeekerPostMapper.class);
  private final JobService jobService = mock(JobService.class);
  private final MemberService memberService = mock(MemberService.class);
  private final ApplicationService applicationService = mock(ApplicationService.class);
  private final MemberBlockPolicy blockPolicy = mock(MemberBlockPolicy.class);
  private final NotificationService notificationService = mock(NotificationService.class);
  private final JobOfferService service =
      new JobOfferService(
          mapper,
          seekerPostMapper,
          jobService,
          memberService,
          applicationService,
          new StaticListableBeanFactory(Map.of("blockPolicy", blockPolicy))
              .getBeanProvider(MemberBlockPolicy.class),
          notificationService,
          CLOCK);

  @BeforeEach
  void stubLockedWrites() {
    when(mapper.cancelBySystemLocked(any(), any()))
        .thenAnswer(invocation -> ((List<?>) invocation.getArgument(0)).size());
    when(mapper.cancelByPoster(any(), any())).thenReturn(1);
    when(mapper.declineByWorker(any(), any())).thenReturn(1);
  }

  @Test
  @DisplayName(
      "[SEK-03] 제안은 공고 lockOwnedForUpdate, 구인자·구직자 member lockForShare, 구직 글 findByIdForShare, 차단 확인 순서로 호출한다")
  void offerLocksInOrder() {
    givenOfferableState();

    service.offer(POST_ID, POSTER_ID, new JobOfferRequest(JOB_ID, WORK_DATES, null));

    InOrder order = inOrder(jobService, memberService, seekerPostMapper, blockPolicy, mapper);
    order.verify(jobService).lockOwnedForUpdate(JOB_ID, POSTER_ID);
    order.verify(memberService).lockForShare(List.of(POSTER_ID, WORKER_ID), POSTER_ID);
    order.verify(seekerPostMapper).findByIdForShare(POST_ID);
    order.verify(blockPolicy).isBlocked(POSTER_ID, WORKER_ID);
    order.verify(mapper).insert(any());
    order.verify(mapper).insertDates(any(), eq(WORK_DATES));
  }

  @Test
  @DisplayName(
      "[SEK-07] 다시 부르기 제안은 공고 lockOwnedForUpdate, 구인자·작업자 member lockForShare, 차단 확인, INSERT 순서로 호출하고 구직 글을 읽지 않는다")
  void offerWithoutSeekerPostLocksInOrder() {
    givenOfferableState();

    service.offerWithoutSeekerPost(
        WORKER_ID, POSTER_ID, new JobOfferRequest(JOB_ID, WORK_DATES, null));

    InOrder order = inOrder(jobService, memberService, blockPolicy, mapper);
    order.verify(jobService).lockOwnedForUpdate(JOB_ID, POSTER_ID);
    order.verify(memberService).lockForShare(List.of(POSTER_ID, WORKER_ID), POSTER_ID);
    order.verify(blockPolicy).isBlocked(POSTER_ID, WORKER_ID);
    order.verify(mapper).insert(any());
    order.verify(mapper).insertDates(any(), eq(WORK_DATES));
    verify(seekerPostMapper, never()).findById(any());
    verify(seekerPostMapper, never()).findByIdForShare(any());
    verify(seekerPostMapper, never()).isVisibleTo(any(), any());
  }

  @Test
  @DisplayName("[RPT-08] 제안을 보내는 사이 구직 글이 가려져 잠근 뒤 다시 읽은 글이 가려져 있으면 409 INVALID_STATE이고 제안을 넣지 않는다")
  void postBlindedWhileOfferingIsInvalidState() {
    givenOfferableState();
    SeekerPost blinded = seekerPostMapper.findByIdForShare(POST_ID);
    ReflectionTestUtils.setField(blinded, "blindedAt", LocalDateTime.of(2031, 3, 10, 11, 0));

    assertThatThrownBy(
            () -> service.offer(POST_ID, POSTER_ID, new JobOfferRequest(JOB_ID, WORK_DATES, null)))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.INVALID_STATE));

    verify(mapper, never()).insert(any());
  }

  @Test
  @DisplayName("[SEK-07] 다른 회원의 공고로 다시 부르기 제안을 보내면 공고 잠금의 FORBIDDEN이 그대로 나가고 제안을 넣지 않는다")
  void offerWithoutSeekerPostWithOthersJobIsForbidden() {
    when(jobService.lockOwnedForUpdate(JOB_ID, POSTER_ID))
        .thenThrow(new BusinessException(ErrorCode.FORBIDDEN));

    assertThatThrownBy(() ->
            service.offerWithoutSeekerPost(
                WORKER_ID, POSTER_ID, new JobOfferRequest(JOB_ID, WORK_DATES, null)))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.FORBIDDEN));

    verify(mapper, never()).insert(any());
  }

  @Test
  @DisplayName("[SEK-07] 다시 부르기 제안은 seeker_post_id 없이 고정 시계의 시각을 제안 시각으로 넣는다")
  void offerWithoutSeekerPostRecordsFixedClockTime() {
    givenOfferableState();

    service.offerWithoutSeekerPost(
        WORKER_ID, POSTER_ID, new JobOfferRequest(JOB_ID, WORK_DATES, null));

    ArgumentCaptor<JobOffer> inserted = ArgumentCaptor.forClass(JobOffer.class);
    verify(mapper).insert(inserted.capture());
    assertThat(inserted.getValue().getSeekerPostId()).isNull();
    assertThat(inserted.getValue().getOfferedAt()).isEqualTo(LocalDateTime.of(2031, 3, 10, 12, 0));
  }

  @Test
  @DisplayName("[SEK-03] 제안하면 고정 시계의 시각을 제안 시각으로 넣는다")
  void offerRecordsFixedClockTime() {
    givenOfferableState();

    service.offer(POST_ID, POSTER_ID, new JobOfferRequest(JOB_ID, WORK_DATES, null));

    ArgumentCaptor<JobOffer> inserted = ArgumentCaptor.forClass(JobOffer.class);
    verify(mapper).insert(inserted.capture());
    assertThat(inserted.getValue().getOfferedAt()).isEqualTo(LocalDateTime.of(2031, 3, 10, 12, 0));
  }

  @Test
  @DisplayName("[SEK-03] 공고 잠금을 기다리는 사이 자정이 지나 오늘이 첫 작업일이 되면 409 INVALID_STATE이고 제안을 넣지 않는다")
  void midnightCrossedWhileWaitingForLockIsInvalidState() {
    AtomicReference<Instant> instant = new AtomicReference<>(CLOCK.instant());
    JobOfferService crossing = serviceWith(movableClock(instant));
    givenOfferableState();
    JobPost job = jobService.lockOwnedForUpdate(JOB_ID, POSTER_ID);
    when(job.getFirstWorkDate()).thenReturn(TODAY.plusDays(1));
    when(jobService.lockOwnedForUpdate(JOB_ID, POSTER_ID))
        .thenAnswer(call -> {
          instant.set(Instant.parse("2031-03-10T15:00:05Z"));
          return job;
        });

    assertThatThrownBy(
            () -> crossing.offer(POST_ID, POSTER_ID, new JobOfferRequest(JOB_ID, WORK_DATES, null)))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.INVALID_STATE));

    verify(mapper, never()).insert(any());
  }

  @Test
  @DisplayName("[SEK-03] 2단계 뒤 작성자가 ACTIVE가 아니게 되면 409 INVALID_STATE이고 판정 6의 message이며 제안을 넣지 않는다")
  void posterNotActiveIsNotAccepting() {
    givenOfferableState();
    doAnswer(
            MemberLockAnswer.lockedAs(
                new MemberLock(POSTER_ID, MemberType.USER, MemberStatus.ACTIVE),
                new MemberLock(WORKER_ID, MemberType.USER, MemberStatus.SUSPENDED)))
        .when(memberService)
        .lockForShare(any(), any());

    assertThatThrownBy(
            () -> service.offer(POST_ID, POSTER_ID, new JobOfferRequest(JOB_ID, WORK_DATES, null)))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> {
              assertThat(e.errorCode()).isEqualTo(ErrorCode.INVALID_STATE);
              assertThat(e.getMessage()).isEqualTo("지금은 제안을 받지 않는 구직 글이에요.");
            });

    verify(mapper, never()).insert(any());
  }

  @Test
  @DisplayName("[SEK-03] 다른 회원의 공고로 제안하면 공고 잠금의 FORBIDDEN이 그대로 나가고 제안을 넣지 않는다")
  void offerWithOthersJobIsForbidden() {
    givenOfferableState();
    when(jobService.lockOwnedForUpdate(JOB_ID, POSTER_ID))
        .thenThrow(new BusinessException(ErrorCode.FORBIDDEN));

    assertThatThrownBy(
            () -> service.offer(POST_ID, POSTER_ID, new JobOfferRequest(JOB_ID, WORK_DATES, null)))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.FORBIDDEN));

    verify(mapper, never()).insert(any());
  }

  @Test
  @DisplayName("[SEK-03] 조회된 뒤 차단된 구직자에게 제안하면 409 BLOCKED이고 판정 10의 message이며 제안을 넣지 않는다")
  void blockedAfterViewIsBlocked() {
    givenOfferableState();
    when(blockPolicy.isBlocked(POSTER_ID, WORKER_ID)).thenReturn(true);

    assertThatThrownBy(
            () -> service.offer(POST_ID, POSTER_ID, new JobOfferRequest(JOB_ID, WORK_DATES, null)))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> {
              assertThat(e.errorCode()).isEqualTo(ErrorCode.BLOCKED);
              assertThat(e.getMessage()).isEqualTo("차단 관계인 회원에게는 제안할 수 없어요.");
            });

    verify(mapper, never()).insert(any());
  }

  @Test
  @DisplayName("[SEK-03] 받은 목록에서 OPEN 공고이고 첫 작업일 전인 OFFERED 제안은 acceptable이 true다")
  void openJobBeforeFirstWorkDateIsAcceptable() {
    when(mapper.findReceivedRows(WORKER_ID, null, TODAY, 20, 0))
        .thenReturn(List.of(row(JobStatus.OPEN, 0, TODAY.plusDays(3))));

    JobOfferItem item = firstReceived();

    assertThat(item.acceptable()).isTrue();
    verify(mapper).findReceivedRows(WORKER_ID, null, TODAY, 20, 0);
  }

  @Test
  @DisplayName("[SEK-03] 받은 목록에서 제안한 날짜가 가득 차 CLOSED인 공고의 OFFERED 제안은 acceptable이 false다")
  void fullClosedJobIsNotAcceptable() {
    when(mapper.findReceivedRows(WORKER_ID, null, TODAY, 20, 0))
        .thenReturn(List.of(row(JobStatus.CLOSED, 1, TODAY.plusDays(3))));

    JobOfferItem item = firstReceived();

    assertThat(item.acceptable()).isFalse();
  }

  @Test
  @DisplayName("[SEK-03] 철회는 공고 lockForUpdate, 제안 findByIdForUpdate 순서로 잠근 뒤 바꾼다")
  void cancelLocksInOrder() {
    givenCancelableOffer();

    service.cancel(OFFER_ID, POSTER_ID);

    InOrder order = inOrder(jobService, mapper);
    order.verify(jobService).lockForUpdate(JOB_ID);
    order.verify(mapper).findByIdForUpdate(OFFER_ID);
    order.verify(mapper).cancelByPoster(eq(OFFER_ID), any());
  }

  @Test
  @DisplayName("[SEK-03] 철회는 고정 시계의 시각을 철회 시각으로 넣는다")
  void cancelRecordsFixedClockTime() {
    givenCancelableOffer();

    service.cancel(OFFER_ID, POSTER_ID);

    verify(mapper).cancelByPoster(OFFER_ID, LocalDateTime.of(2031, 3, 10, 12, 0));
  }

  @Test
  @DisplayName("[SEK-03] 구인자가 아닌 회원이 철회하면 403 FORBIDDEN이고 제안을 바꾸지 않는다")
  void cancelByNonPosterIsForbidden() {
    givenCancelableOffer();

    assertThatThrownBy(() -> service.cancel(OFFER_ID, WORKER_ID))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.FORBIDDEN));

    verify(mapper, never()).cancelByPoster(any(), any());
  }

  @Test
  @DisplayName("[SEK-03] 공고의 구인자가 아닌 회원이 공고별 목록을 조회하면 403 FORBIDDEN이고 목록을 읽지 않는다")
  void listByJobByNonPosterIsForbidden() {
    when(jobService.requireViewable(JOB_ID, new Viewer(WORKER_ID, false)))
        .thenReturn(new JobView(JOB_ID, POSTER_ID, JobStatus.OPEN, TODAY, TODAY));

    assertThatThrownBy(() -> service.listByJob(JOB_ID, WORKER_ID, null, new PageRequest(0, 20)))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.FORBIDDEN));

    verify(mapper, never()).findByJobRows(any(), any(), any(), anyInt(), anyLong());
  }

  @Test
  @DisplayName("[SEK-03] 공고별 목록은 고정 시계의 오늘로 조회한다")
  void listByJobReadsWithFixedToday() {
    when(jobService.requireViewable(JOB_ID, new Viewer(POSTER_ID, false)))
        .thenReturn(new JobView(JOB_ID, POSTER_ID, JobStatus.OPEN, TODAY, TODAY));

    service.listByJob(JOB_ID, POSTER_ID, null, new PageRequest(0, 20));

    verify(mapper).findByJobRows(JOB_ID, null, TODAY, 20, 0);
  }

  private JobOfferService serviceWith(Clock clock) {
    return new JobOfferService(
        mapper,
        seekerPostMapper,
        jobService,
        memberService,
        applicationService,
        new StaticListableBeanFactory(Map.of("blockPolicy", blockPolicy))
            .getBeanProvider(MemberBlockPolicy.class),
        mock(NotificationService.class),
        clock);
  }

  private static Clock movableClock(AtomicReference<Instant> instant) {
    return new Clock() {
      @Override
      public ZoneId getZone() {
        return CLOCK.getZone();
      }

      @Override
      public Clock withZone(ZoneId zone) {
        return this;
      }

      @Override
      public Instant instant() {
        return instant.get();
      }
    };
  }

  @Test
  @DisplayName(
      "[SEK-03] (E-26) 정지의 일괄 취소는 구직자·구인자 제안 id를 오름차순 목록으로 한 번에 잠그고 고정 시계 시각으로 SYSTEM 취소한다")
  void cancelOfferedByMemberLocksInIdOrderAtFixedTime() {
    when(mapper.findOfferedIdsOfWorker(WORKER_ID)).thenReturn(List.of(30L, 10L));
    when(mapper.findOfferedIdsOfPoster(WORKER_ID)).thenReturn(List.of(20L));
    when(mapper.findByIdsForUpdate(List.of(10L, 20L, 30L)))
        .thenReturn(
            List.of(
                offerRow(10L, OfferStatus.OFFERED),
                offerRow(20L, OfferStatus.OFFERED),
                offerRow(30L, OfferStatus.OFFERED)));

    int canceled = service.cancelOfferedByMember(WORKER_ID);

    assertThat(canceled).isEqualTo(3);
    verify(mapper).findByIdsForUpdate(List.of(10L, 20L, 30L));
    verify(mapper, never()).findByIdForUpdate(any());
    verify(mapper)
        .cancelBySystemLocked(List.of(10L, 20L, 30L), LocalDateTime.of(2031, 3, 10, 12, 0));
  }

  @Test
  @DisplayName("[SEK-03] (E-26) 잠근 사이 OFFERED가 아니게 된 제안은 취소하지 않고 건수에서 뺀다")
  void cancelOfferedSkipsRowsNoLongerOffered() {
    when(mapper.findOfferedIdsOfWorker(WORKER_ID)).thenReturn(List.of(10L, 20L));
    when(mapper.findByIdsForUpdate(List.of(10L, 20L)))
        .thenReturn(
            List.of(offerRow(10L, OfferStatus.OFFERED), offerRow(20L, OfferStatus.ACCEPTED)));

    int canceled = service.cancelOfferedOfWorker(WORKER_ID);

    assertThat(canceled).isEqualTo(1);
    verify(mapper).cancelBySystemLocked(List.of(10L), LocalDateTime.of(2031, 3, 10, 12, 0));
    verify(mapper, times(1)).cancelBySystemLocked(any(), any());
  }

  @Test
  @DisplayName("[SEK-03] (E-26) 차단의 일괄 취소는 양방향 제안 id를 오름차순 목록으로 한 번에 잠그고 취소한다")
  void cancelOfferedBetweenCoversBothDirections() {
    when(mapper.findOfferedIdsBetween(POSTER_ID, WORKER_ID)).thenReturn(List.of(20L));
    when(mapper.findOfferedIdsBetween(WORKER_ID, POSTER_ID)).thenReturn(List.of(10L));
    when(mapper.findByIdsForUpdate(List.of(10L, 20L)))
        .thenReturn(
            List.of(offerRow(10L, OfferStatus.OFFERED), offerRow(20L, OfferStatus.OFFERED)));

    int canceled = service.cancelOfferedBetween(POSTER_ID, WORKER_ID);

    assertThat(canceled).isEqualTo(2);
    verify(mapper).findByIdsForUpdate(List.of(10L, 20L));
    verify(mapper, never()).findByIdForUpdate(any());
    verify(mapper).cancelBySystemLocked(List.of(10L, 20L), LocalDateTime.of(2031, 3, 10, 12, 0));
  }

  @Test
  @DisplayName("[SEK-03] (E-26) 공고 취소의 일괄 취소는 그 공고의 OFFERED 제안을 고정 시계 시각으로 취소한다")
  void cancelOfferedByJobRecordsFixedTime() {
    when(mapper.findOfferedIdsOfJobs(List.of(JOB_ID))).thenReturn(List.of(10L));
    when(mapper.findByIdsForUpdate(List.of(10L)))
        .thenReturn(List.of(offerRow(10L, OfferStatus.OFFERED)));

    int canceled = service.cancelOfferedByJob(JOB_ID);

    assertThat(canceled).isEqualTo(1);
    verify(mapper).cancelBySystemLocked(List.of(10L), LocalDateTime.of(2031, 3, 10, 12, 0));
  }

  @Test
  @DisplayName("[BAT-01] (E-26) 모집 마감 대상 공고가 없으면 제안 취소는 0건이고 제안을 조회하지 않는다")
  void cancelOfferedOfStartedJobsWithoutJobsDoesNothing() {
    assertThat(service.cancelOfferedOfStartedJobs(List.of())).isZero();

    verify(mapper, never()).findOfferedIdsOfJobs(any());
    verify(mapper, never()).findByIdsForUpdate(any());
  }

  @Test
  @DisplayName("[BAT-01] (E-26) 모집 마감 대상 공고들의 OFFERED 제안을 고정 시계 시각으로 취소한다")
  void cancelOfferedOfStartedJobsRecordsFixedTime() {
    when(mapper.findOfferedIdsOfJobs(List.of(JOB_ID))).thenReturn(List.of(10L));
    when(mapper.findByIdsForUpdate(List.of(10L)))
        .thenReturn(List.of(offerRow(10L, OfferStatus.OFFERED)));

    int canceled = service.cancelOfferedOfStartedJobs(List.of(JOB_ID));

    assertThat(canceled).isEqualTo(1);
    verify(mapper).cancelBySystemLocked(List.of(10L), LocalDateTime.of(2031, 3, 10, 12, 0));
  }

  @Test
  @DisplayName("[BAT-01] (E-26) 모집 마감 대상 공고의 제안은 공고와 무관하게 id 오름차순 목록으로 한 번에 잠그고 한 행씩 잠그지 않는다")
  void cancelOfferedOfStartedJobsLocksOffersAcrossJobsInIdOrder() {
    when(mapper.findOfferedIdsOfJobs(List.of(JOB_ID, 6L))).thenReturn(List.of(30L, 10L));
    when(mapper.findByIdsForUpdate(List.of(10L, 30L)))
        .thenReturn(
            List.of(offerRow(10L, OfferStatus.OFFERED), offerRow(30L, OfferStatus.OFFERED)));

    int canceled = service.cancelOfferedOfStartedJobs(List.of(JOB_ID, 6L));

    assertThat(canceled).isEqualTo(2);
    verify(mapper).findByIdsForUpdate(List.of(10L, 30L));
    verify(mapper, never()).findByIdForUpdate(any());
    verify(mapper).cancelBySystemLocked(List.of(10L, 30L), LocalDateTime.of(2031, 3, 10, 12, 0));
  }

  @Test
  @DisplayName("[BAT-01] (E-26) 모집 마감 대상 공고의 제안을 잠근 뒤 OFFERED가 아닌 행은 바꾸지 않고 건수에서 뺀다")
  void cancelOfferedOfStartedJobsSkipsRowsNoLongerOffered() {
    when(mapper.findOfferedIdsOfJobs(List.of(JOB_ID))).thenReturn(List.of(10L, 20L));
    when(mapper.findByIdsForUpdate(List.of(10L, 20L)))
        .thenReturn(
            List.of(offerRow(10L, OfferStatus.OFFERED), offerRow(20L, OfferStatus.DECLINED)));

    int canceled = service.cancelOfferedOfStartedJobs(List.of(JOB_ID));

    assertThat(canceled).isEqualTo(1);
    verify(mapper).cancelBySystemLocked(List.of(10L), LocalDateTime.of(2031, 3, 10, 12, 0));
    verify(mapper, times(1)).cancelBySystemLocked(any(), any());
  }

  @Test
  @DisplayName("[SEK-03] (E-26) 잠근 제안이 모두 OFFERED가 아니면 일괄 취소 문을 부르지 않고 0건을 돌려준다")
  void cancelOfferedSkipsLockedWriteWhenNoneOffered() {
    when(mapper.findOfferedIdsOfWorker(WORKER_ID)).thenReturn(List.of(10L, 20L));
    when(mapper.findByIdsForUpdate(List.of(10L, 20L)))
        .thenReturn(
            List.of(offerRow(10L, OfferStatus.ACCEPTED), offerRow(20L, OfferStatus.DECLINED)));

    int canceled = service.cancelOfferedOfWorker(WORKER_ID);

    assertThat(canceled).isZero();
    verify(mapper, never()).cancelBySystemLocked(any(), any());
  }

  @Test
  @DisplayName("[BAT-01] (E-26) 모집 마감 대상 공고에 취소할 제안이 0건이면 잠금 조회를 부르지 않는다")
  void cancelOfferedOfStartedJobsWithoutTargetsDoesNotLock() {
    when(mapper.findOfferedIdsOfJobs(List.of(JOB_ID))).thenReturn(List.of());

    int canceled = service.cancelOfferedOfStartedJobs(List.of(JOB_ID));

    assertThat(canceled).isZero();
    verify(mapper, never()).findByIdsForUpdate(any());
  }

  private JobOffer offerRow(long id, OfferStatus status) {
    JobOffer offer =
        JobOffer.offer(
            JOB_ID, POST_ID, POSTER_ID, WORKER_ID, null, LocalDateTime.of(2031, 3, 5, 9, 0));
    ReflectionTestUtils.setField(offer, "id", id);
    ReflectionTestUtils.setField(offer, "status", status);
    return offer;
  }

  private void givenCancelableOffer() {
    JobOffer offer =
        JobOffer.offer(
            JOB_ID, POST_ID, POSTER_ID, WORKER_ID, null, LocalDateTime.of(2031, 3, 5, 9, 0));
    when(mapper.findById(OFFER_ID)).thenReturn(offer);
    when(mapper.findByIdForUpdate(OFFER_ID)).thenReturn(offer);
    JobPost job = mock(JobPost.class);
    when(job.getTitle()).thenReturn("공고");
    when(jobService.lockForUpdate(JOB_ID)).thenReturn(job);
    when(mapper.findRowById(eq(OFFER_ID), any()))
        .thenReturn(row(JobStatus.OPEN, 0, TODAY.plusDays(5)));
  }

  @Test
  @DisplayName(
      "[SEK-04] 수락은 공고 lockForUpdate, 회원 lockForShare, acceptOffered(지원·근무 INSERT), 제안 UPDATE 순서로 호출한다")
  void acceptLocksInOrder() {
    givenCancelableOffer();
    LocalDateTime acceptedAt = LocalDateTime.of(2031, 3, 10, 12, 0);
    JobPost job = mock(JobPost.class);
    when(jobService.lockForUpdate(JOB_ID)).thenReturn(job);
    when(mapper.findWorkDates(OFFER_ID)).thenReturn(WORK_DATES);
    when(applicationService.acceptOffered(job, WORKER_ID, WORK_DATES, acceptedAt)).thenReturn(88L);
    when(mapper.acceptByWorker(OFFER_ID, 88L, acceptedAt)).thenReturn(1);

    service.accept(OFFER_ID, WORKER_ID);

    InOrder order = inOrder(jobService, memberService, applicationService, mapper);
    order.verify(jobService).lockForUpdate(JOB_ID);
    order.verify(memberService).lockForShare(List.of(POSTER_ID, WORKER_ID), WORKER_ID);
    order.verify(applicationService).acceptOffered(job, WORKER_ID, WORK_DATES, acceptedAt);
    order.verify(mapper).acceptByWorker(OFFER_ID, 88L, acceptedAt);
  }

  @Test
  @DisplayName(
      "[SEK-04] 거절은 공고 lockForUpdate, 제안 findByIdForUpdate, 제안 UPDATE 순서로 호출하고 고정 시계의 시각을 응답 시각으로 넣는다")
  void declineLocksInOrder() {
    givenCancelableOffer();

    service.decline(OFFER_ID, WORKER_ID);

    InOrder order = inOrder(jobService, mapper);
    order.verify(jobService).lockForUpdate(JOB_ID);
    order.verify(mapper).findByIdForUpdate(OFFER_ID);
    order.verify(mapper).declineByWorker(OFFER_ID, LocalDateTime.of(2031, 3, 10, 12, 0));
  }

  @Test
  @DisplayName("[SEK-04] 구직자가 아닌 회원이 수락·거절하면 403 FORBIDDEN이고 잠그지도 제안을 바꾸지도 않는다")
  void respondByNonWorkerIsForbidden() {
    givenCancelableOffer();

    assertThatThrownBy(() -> service.accept(OFFER_ID, POSTER_ID))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.FORBIDDEN));
    assertThatThrownBy(() -> service.decline(OFFER_ID, POSTER_ID))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.FORBIDDEN));

    verify(jobService, never()).lockForUpdate(any(Long.class));
    verify(mapper, never()).acceptByWorker(any(), any(), any());
    verify(mapper, never()).declineByWorker(any(), any());
  }

  @Test
  @DisplayName("[SEK-03] 잠근 제안의 철회가 한 행도 바꾸지 않으면 IllegalStateException이고 구직자에게 알리지 않는다")
  void cancelFailsWhenNoRowChanged() {
    givenCancelableOffer();
    when(mapper.cancelByPoster(any(), any())).thenReturn(0);

    assertThatThrownBy(() -> service.cancel(OFFER_ID, POSTER_ID))
        .isInstanceOf(IllegalStateException.class);

    verifyNoInteractions(notificationService);
  }

  @Test
  @DisplayName("[SEK-04] 잠근 제안의 거절이 한 행도 바꾸지 않으면 IllegalStateException이고 구인자에게 알리지 않는다")
  void declineFailsWhenNoRowChanged() {
    givenCancelableOffer();
    when(mapper.declineByWorker(any(), any())).thenReturn(0);

    assertThatThrownBy(() -> service.decline(OFFER_ID, WORKER_ID))
        .isInstanceOf(IllegalStateException.class);

    verifyNoInteractions(notificationService);
  }

  private JobOfferItem firstReceived() {
    return service.listReceived(WORKER_ID, null, new PageRequest(0, 20)).content().get(0);
  }

  private void givenOfferableState() {
    SeekerPost post =
        SeekerPost.create(
            WORKER_ID,
            "제목",
            "47",
            null,
            120000,
            WageType.DAILY,
            null,
            TODAY.plusDays(2),
            TODAY.plusDays(3),
            LocalDateTime.of(2031, 3, 1, 9, 0));
    when(seekerPostMapper.findById(POST_ID)).thenReturn(post);
    when(seekerPostMapper.isVisibleTo(POST_ID, POSTER_ID)).thenReturn(true);
    when(seekerPostMapper.findByIdForShare(POST_ID)).thenReturn(post);
    JobPost job = mock(JobPost.class);
    when(job.getId()).thenReturn(JOB_ID);
    when(job.getPosterId()).thenReturn(POSTER_ID);
    when(job.getStatus()).thenReturn(JobStatus.OPEN);
    when(job.getFirstWorkDate()).thenReturn(TODAY.plusDays(5));
    when(job.getHeadcount()).thenReturn(3);
    when(jobService.requireWorkDatesOf(JOB_ID, WORK_DATES)).thenReturn(WORK_DATES);
    when(jobService.findFullDates(job, WORK_DATES)).thenReturn(List.of());
    when(jobService.lockOwnedForUpdate(JOB_ID, POSTER_ID)).thenReturn(job);
    when(memberService.lockForShare(any(), any()))
        .thenAnswer(
            MemberLockAnswer.lockedAs(
                new MemberLock(POSTER_ID, MemberType.USER, MemberStatus.ACTIVE),
                new MemberLock(WORKER_ID, MemberType.USER, MemberStatus.ACTIVE)));
    when(applicationService.findHistory(JOB_ID, WORKER_ID))
        .thenReturn(new ApplicantHistory(false, false));
    when(mapper.findRowById(any(), any())).thenReturn(row(JobStatus.OPEN, 0, TODAY.plusDays(5)));
  }

  private static JobOfferRow row(JobStatus jobStatus, int fullDateCount, LocalDate firstWorkDate) {
    LocalDateTime at = LocalDateTime.of(2031, 3, 5, 9, 0);
    return new JobOfferRow(
        1L,
        OfferStatus.OFFERED,
        null,
        null,
        at,
        null,
        null,
        POST_ID,
        null,
        JOB_ID,
        "공고",
        jobStatus,
        "47",
        "경북",
        firstWorkDate,
        firstWorkDate,
        firstWorkDate.toString(),
        120000,
        null,
        null,
        null,
        0,
        3,
        fullDateCount > 0 ? 0 : 2,
        firstWorkDate.toString(),
        fullDateCount,
        POSTER_ID,
        "구인자",
        null,
        0,
        0,
        0,
        0);
  }
}
