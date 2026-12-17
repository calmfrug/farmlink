package com.farmlink.job;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.farmlink.common.code.service.CommonCodeService;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.common.file.FileStorage;
import com.farmlink.common.file.JobFilesDeletedEvent;
import com.farmlink.job.domain.JobPost;
import com.farmlink.job.domain.JobStatus;
import com.farmlink.job.domain.JobViewRow;
import com.farmlink.job.mapper.JobMapper;
import com.farmlink.job.service.ApplicationActivityChecker;
import com.farmlink.job.service.JobDetailConverter;
import com.farmlink.job.service.JobService;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.service.MemberService;
import com.farmlink.notification.service.NotificationService;
import com.farmlink.support.OfferCheckers;
import com.farmlink.support.ReportCheckers;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InOrder;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;

class JobDeleteServiceTest {

  private static final long JOB_ID = 5L;
  private static final long POSTER_ID = 7L;
  private static final Clock CLOCK =
      Clock.fixed(Instant.parse("2031-04-01T03:00:00Z"), ZoneId.of("Asia/Seoul"));

  private final JobMapper mapper = mock(JobMapper.class);
  private final ApplicationActivityChecker checker = mock(ApplicationActivityChecker.class);
  private final ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
  private final JobPost post = mock(JobPost.class);

  private JobService service;

  @BeforeEach
  @SuppressWarnings("unchecked")
  void setUp() {
    ObjectProvider<ApplicationActivityChecker> provider = mock(ObjectProvider.class);
    when(provider.getIfAvailable(any(Supplier.class))).thenReturn(checker);
    service =
        new JobService(
            mapper,
            null,
            mock(MemberService.class),
            mock(CommonCodeService.class),
            mock(JobDetailConverter.class),
            provider,
            OfferCheckers.none(),
            ReportCheckers.none(),
            mock(FileStorage.class),
            publisher,
            mock(NotificationService.class),
            CLOCK);
    when(post.getPosterId()).thenReturn(POSTER_ID);
    when(mapper.findPostForUpdate(JOB_ID)).thenReturn(post);
  }

  @Test
  @DisplayName("[JOB-01] (E-13) REJECTED 지원 행이 있는 OPEN 공고를 삭제하면 409 INVALID_STATE이고 행을 지우지 않는다")
  void rejectedApplicationBlocksDelete() {
    when(post.getStatus()).thenReturn(JobStatus.OPEN);
    when(checker.hasAnyApplication(JOB_ID)).thenReturn(true);

    assertInvalidState();

    verify(mapper, never()).deletePost(any());
    verify(publisher, never()).publishEvent(any(Object.class));
  }

  @ParameterizedTest
  @EnumSource(
      value = JobStatus.class,
      names = {"CLOSED", "COMPLETED", "CANCELED", "HIDDEN"})
  @DisplayName("[JOB-01] (E-13) CLOSED·COMPLETED·CANCELED·HIDDEN 공고를 삭제하면 409 INVALID_STATE다")
  void nonDeletableStatusIsConflict(JobStatus status) {
    when(post.getStatus()).thenReturn(status);

    assertInvalidState();

    verify(mapper, never()).deletePost(any());
  }

  @ParameterizedTest
  @EnumSource(
      value = JobStatus.class,
      names = {"OPEN"})
  @DisplayName("[JOB-01] (E-13) 지원 이력이 없는 OPEN 공고는 사진 이름을 읽고 행을 지운 뒤 이벤트를 발행한다")
  void deletesAndPublishes(JobStatus status) {
    when(post.getStatus()).thenReturn(status);
    when(checker.hasAnyApplication(JOB_ID)).thenReturn(false);
    when(mapper.findStoredNames(JOB_ID)).thenReturn(List.of("a", "b"));

    service.delete(JOB_ID, POSTER_ID);

    InOrder order = inOrder(mapper, publisher);
    order.verify(mapper).findStoredNames(JOB_ID);
    order.verify(mapper).deletePost(JOB_ID);
    order.verify(publisher).publishEvent(new JobFilesDeletedEvent(List.of("a", "b")));
  }

  @Test
  @DisplayName("[JOB-01] 구인자가 아닌 회원이 조회할 수 있는 공고를 삭제하면 403 FORBIDDEN이고 행을 지우지 않는다")
  void strangerIsForbidden() {
    when(mapper.findViewRow(JOB_ID))
        .thenReturn(
            new JobViewRow(
                JOB_ID,
                POSTER_ID,
                JobStatus.OPEN,
                LocalDate.of(2031, 4, 11),
                LocalDate.of(2031, 4, 11),
                MemberStatus.ACTIVE,
                null));

    assertThatThrownBy(() -> service.delete(JOB_ID, POSTER_ID + 1))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.FORBIDDEN));

    verify(mapper, never()).deletePost(any());
    verify(publisher, never()).publishEvent(any(Object.class));
  }

  private void assertInvalidState() {
    assertThatThrownBy(() -> service.delete(JOB_ID, POSTER_ID))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.INVALID_STATE));
  }
}
