package com.farmlink.review;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.farmlink.application.domain.ApplicationStatus;
import com.farmlink.application.dto.ApplicationParties;
import com.farmlink.application.service.ApplicationService;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.job.service.JobService;
import com.farmlink.member.domain.MemberLock;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.domain.MemberType;
import com.farmlink.member.service.MemberService;
import com.farmlink.review.domain.Review;
import com.farmlink.review.domain.ReviewRow;
import com.farmlink.review.dto.ReviewItem;
import com.farmlink.review.dto.ReviewRequest;
import com.farmlink.review.mapper.ReviewMapper;
import com.farmlink.review.service.ReviewService;
import com.farmlink.support.MemberLockAnswer;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.dao.DuplicateKeyException;

class ReviewCreateServiceTest {

  private static final long APPLICATION_ID = 3L;
  private static final long JOB_ID = 5L;
  private static final long POSTER_ID = 7L;
  private static final long WORKER_ID = 9L;
  private static final LocalDateTime FINISHED_AT = LocalDateTime.of(2031, 3, 30, 18, 0);
  private static final Clock CLOCK =
      Clock.fixed(Instant.parse("2031-04-01T03:00:00Z"), ZoneId.of("Asia/Seoul"));

  private final ReviewMapper mapper = mock(ReviewMapper.class);
  private final ApplicationService applicationService = mock(ApplicationService.class);
  private final MemberService memberService = mock(MemberService.class);
  private final JobService jobService = mock(JobService.class);
  private final ReviewService service =
      new ReviewService(mapper, applicationService, memberService, jobService, CLOCK);

  @ParameterizedTest
  @EnumSource(
      value = ApplicationStatus.class,
      names = {"ACCEPTED", "CANCELED"})
  @DisplayName("[REV-01] ACCEPTED·CANCELED 지원을 당사자가 평가하면 409 INVALID_STATE이고 저장하지 않는다")
  void notFinishedIsInvalidState(ApplicationStatus status) {
    givenParties(status, null);

    assertThatThrownBy(() -> service.create(APPLICATION_ID, WORKER_ID, request()))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.INVALID_STATE));

    verify(mapper, never()).insert(any());
  }

  @Test
  @DisplayName(
      "[REV-01] peekParties 값이 COMPLETED여도 getParties가 CANCELED면 409 INVALID_STATE다 (상태는 잠근 뒤 값)")
  void stateComesFromLockedRead() {
    givenLocks(MemberStatus.ACTIVE, MemberStatus.ACTIVE);
    when(applicationService.peekParties(APPLICATION_ID))
        .thenReturn(
            new ApplicationParties(
                APPLICATION_ID,
                POSTER_ID,
                WORKER_ID,
                JOB_ID,
                ApplicationStatus.COMPLETED,
                FINISHED_AT));
    when(applicationService.getParties(APPLICATION_ID))
        .thenReturn(
            new ApplicationParties(
                APPLICATION_ID, POSTER_ID, WORKER_ID, JOB_ID, ApplicationStatus.CANCELED, null));
    when(mapper.findRowById(any()))
        .thenReturn(
            new ReviewRow(
                1L,
                APPLICATION_ID,
                WORKER_ID,
                "김농부",
                MemberStatus.ACTIVE,
                4,
                null,
                LocalDateTime.of(2031, 4, 1, 12, 0)));

    assertThatThrownBy(() -> service.create(APPLICATION_ID, WORKER_ID, request()))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.INVALID_STATE));

    verify(applicationService).getParties(APPLICATION_ID);
    verify(mapper, never()).insert(any());
  }

  @Test
  @DisplayName("[REV-01] NO_SHOW 지원을 작업자가 평가하면 403 FORBIDDEN이고 저장하지 않는다")
  void workerOnNoShowIsForbidden() {
    givenParties(ApplicationStatus.NO_SHOW, FINISHED_AT);

    assertThatThrownBy(() -> service.create(APPLICATION_ID, WORKER_ID, request()))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.FORBIDDEN));

    verify(mapper, never()).insert(any());
  }

  @Test
  @DisplayName("[REV-01] 당사자가 아닌 회원이 평가하면 공고를 조회할 수 있는지 본 뒤 403 FORBIDDEN이고 잠그지 않는다")
  void strangerIsForbiddenBeforeLocking() {
    when(applicationService.peekParties(APPLICATION_ID))
        .thenReturn(
            new ApplicationParties(APPLICATION_ID, POSTER_ID, WORKER_ID, JOB_ID, null, null));

    assertThatThrownBy(() -> service.create(APPLICATION_ID, 99L, request()))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.FORBIDDEN));

    verify(jobService).requireViewable(JOB_ID, new com.farmlink.job.dto.Viewer(99L, false));
    verify(memberService, never()).lockForShare(any(), any());
    verify(applicationService, never()).getParties(any());
  }

  @Test
  @DisplayName(
      "[REV-01] 평가 작성은 peekParties, 구인자·작업자 lockForShare, getParties, INSERT 순서이고 고정 시각을 저장한다")
  void locksBeforeReadingThenInsertsAtFixedTime() {
    givenParties(ApplicationStatus.COMPLETED, FINISHED_AT);
    when(mapper.findRowById(any()))
        .thenReturn(
            new ReviewRow(
                1L,
                APPLICATION_ID,
                WORKER_ID,
                "김농부",
                MemberStatus.ACTIVE,
                4,
                null,
                LocalDateTime.of(2031, 4, 1, 12, 0)));

    ReviewItem item = service.create(APPLICATION_ID, WORKER_ID, request());

    InOrder order = inOrder(applicationService, memberService, mapper);
    order.verify(applicationService).peekParties(APPLICATION_ID);
    order.verify(memberService).lockForShare(List.of(POSTER_ID, WORKER_ID), WORKER_ID);
    order.verify(applicationService).getParties(APPLICATION_ID);
    ArgumentCaptor<Review> saved = ArgumentCaptor.forClass(Review.class);
    order.verify(mapper).insert(saved.capture());
    assertThat(saved.getValue().getCreatedAt()).isEqualTo(LocalDateTime.of(2031, 4, 1, 12, 0));
    assertThat(saved.getValue().getRevieweeId()).isEqualTo(POSTER_ID);
    assertThat(saved.getValue().getReviewerId()).isEqualTo(WORKER_ID);
    assertThat(item.reviewerId()).isEqualTo(WORKER_ID);
  }

  @Test
  @DisplayName("[REV-01] 유니크 제약 위반은 409 DUPLICATE로 바꾼다")
  void uniqueViolationIsDuplicate() {
    givenParties(ApplicationStatus.COMPLETED, FINISHED_AT);
    doThrow(new DuplicateKeyException("uk_review_application_reviewer")).when(mapper).insert(any());

    assertThatThrownBy(() -> service.create(APPLICATION_ID, WORKER_ID, request()))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.DUPLICATE));
  }

  @ParameterizedTest
  @EnumSource(
      value = MemberStatus.class,
      names = {"SUSPENDED", "WITHDRAWN"})
  @DisplayName("[REV-01] 잠근 뒤 읽은 작성자가 SUSPENDED·WITHDRAWN이면 409 INVALID_STATE이고 저장하지 않는다")
  void inactiveReviewerIsInvalidState(MemberStatus reviewerStatus) {
    givenParties(ApplicationStatus.COMPLETED, FINISHED_AT);
    givenLocks(MemberStatus.ACTIVE, reviewerStatus);

    assertThatThrownBy(() -> service.create(APPLICATION_ID, WORKER_ID, request()))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.INVALID_STATE));

    verify(mapper, never()).insert(any());
  }

  @Test
  @DisplayName("[REV-01] 평가 대상이 SUSPENDED여도 작성자가 ACTIVE면 저장한다")
  void suspendedRevieweeCanBeReviewed() {
    givenParties(ApplicationStatus.COMPLETED, FINISHED_AT);
    givenLocks(MemberStatus.SUSPENDED, MemberStatus.ACTIVE);
    when(mapper.findRowById(any()))
        .thenReturn(
            new ReviewRow(
                1L,
                APPLICATION_ID,
                WORKER_ID,
                "김농부",
                MemberStatus.ACTIVE,
                4,
                null,
                LocalDateTime.of(2031, 4, 1, 12, 0)));

    ReviewItem item = service.create(APPLICATION_ID, WORKER_ID, request());

    ArgumentCaptor<Review> saved = ArgumentCaptor.forClass(Review.class);
    verify(mapper).insert(saved.capture());
    assertThat(saved.getValue().getRevieweeId()).isEqualTo(POSTER_ID);
    assertThat(item.reviewerId()).isEqualTo(WORKER_ID);
  }

  @ParameterizedTest
  @EnumSource(
      value = MemberStatus.class,
      names = {"SUSPENDED", "WITHDRAWN"})
  @DisplayName("[REV-01] 구인자가 작성자이고 잠근 뒤 구인자가 SUSPENDED·WITHDRAWN이면 409 INVALID_STATE이고 저장하지 않는다")
  void inactivePosterReviewerIsInvalidState(MemberStatus posterStatus) {
    givenParties(ApplicationStatus.COMPLETED, FINISHED_AT);
    givenLocks(posterStatus, MemberStatus.ACTIVE);

    assertThatThrownBy(() -> service.create(APPLICATION_ID, POSTER_ID, request()))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.INVALID_STATE));

    verify(mapper, never()).insert(any());
  }

  @Test
  @DisplayName("[REV-01] 구인자가 작성자이면 작업자가 SUSPENDED여도 저장한다")
  void posterCanReviewSuspendedWorker() {
    givenParties(ApplicationStatus.COMPLETED, FINISHED_AT);
    givenLocks(MemberStatus.ACTIVE, MemberStatus.SUSPENDED);
    when(mapper.findRowById(any()))
        .thenReturn(
            new ReviewRow(
                1L,
                APPLICATION_ID,
                POSTER_ID,
                "박구인",
                MemberStatus.ACTIVE,
                4,
                null,
                LocalDateTime.of(2031, 4, 1, 12, 0)));

    ReviewItem item = service.create(APPLICATION_ID, POSTER_ID, request());

    ArgumentCaptor<Review> saved = ArgumentCaptor.forClass(Review.class);
    verify(mapper).insert(saved.capture());
    assertThat(saved.getValue().getRevieweeId()).isEqualTo(WORKER_ID);
    assertThat(item.reviewerId()).isEqualTo(POSTER_ID);
  }

  private void givenLocks(MemberStatus posterStatus, MemberStatus workerStatus) {
    when(memberService.lockForShare(eq(List.of(POSTER_ID, WORKER_ID)), any()))
        .thenAnswer(
            MemberLockAnswer.lockedAs(
                new MemberLock(POSTER_ID, MemberType.USER, posterStatus),
                new MemberLock(WORKER_ID, MemberType.USER, workerStatus)));
  }

  private void givenParties(ApplicationStatus status, LocalDateTime finishedAt) {
    givenLocks(MemberStatus.ACTIVE, MemberStatus.ACTIVE);
    when(applicationService.peekParties(APPLICATION_ID))
        .thenReturn(
            new ApplicationParties(APPLICATION_ID, POSTER_ID, WORKER_ID, JOB_ID, null, null));
    when(applicationService.getParties(APPLICATION_ID))
        .thenReturn(
            new ApplicationParties(
                APPLICATION_ID, POSTER_ID, WORKER_ID, JOB_ID, status, finishedAt));
  }

  private static ReviewRequest request() {
    return new ReviewRequest(4, null);
  }
}
