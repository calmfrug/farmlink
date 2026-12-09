package com.farmlink.job;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.common.file.FileStorage;
import com.farmlink.common.file.StoredFile;
import com.farmlink.common.file.ValidatedFile;
import com.farmlink.job.domain.JobFileRow;
import com.farmlink.job.domain.JobPost;
import com.farmlink.job.domain.JobPostFile;
import com.farmlink.job.domain.JobStatus;
import com.farmlink.job.mapper.JobMapper;
import com.farmlink.job.service.ApplicationActivityChecker;
import com.farmlink.job.service.JobDetailConverter;
import com.farmlink.job.service.JobService;
import com.farmlink.member.domain.MemberLock;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.domain.MemberType;
import com.farmlink.member.service.MemberService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class JobFileServiceTest {

  private static final long JOB_ID = 5L;
  private static final long POSTER_ID = 7L;
  private static final long FILE_ID = 9L;
  private static final Clock CLOCK =
      Clock.fixed(Instant.parse("2031-04-01T03:00:00Z"), ZoneId.of("Asia/Seoul"));
  private static final LocalDate TODAY = LocalDate.of(2031, 4, 1);
  private static final LocalDateTime NOW = LocalDateTime.of(2031, 4, 1, 12, 0, 0);
  private static final MockMultipartFile FILE =
      new MockMultipartFile("file", "a.png", "image/png", new byte[] {1});

  private final JobMapper mapper = mock(JobMapper.class);
  private final MemberService memberService = mock(MemberService.class);
  private final FileStorage fileStorage = mock(FileStorage.class);
  private final ApplicationActivityChecker checker = mock(ApplicationActivityChecker.class);
  private final ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);

  private JobService service;

  @BeforeEach
  @SuppressWarnings("unchecked")
  void setUp() {
    TransactionSynchronizationManager.initSynchronization();
    ObjectProvider<ApplicationActivityChecker> provider = mock(ObjectProvider.class);
    when(provider.getIfAvailable(any(Supplier.class))).thenReturn(checker);
    service =
        new JobService(
            mapper,
            memberService,
            null,
            mock(JobDetailConverter.class),
            provider,
            fileStorage,
            publisher,
            CLOCK);
    when(memberService.lockForShare(List.of(POSTER_ID)))
        .thenReturn(List.of(new MemberLock(POSTER_ID, MemberType.USER, MemberStatus.ACTIVE)));
  }

  @AfterEach
  void tearDown() {
    TransactionSynchronizationManager.clearSynchronization();
  }

  @ParameterizedTest
  @EnumSource(
      value = JobStatus.class,
      names = {"CLOSED", "COMPLETED", "CANCELED"})
  @DisplayName("[JOB-02] (E-04) CLOSED·COMPLETED·CANCELED 공고에 올리면 409 INVALID_STATE다")
  void uploadToUneditableIsConflict(JobStatus status) {
    locked(status, TODAY.plusDays(10));

    assertThatThrownBy(() -> service.addFile(JOB_ID, POSTER_ID, FILE))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.INVALID_STATE));
    verify(fileStorage, never()).store(any());
  }

  @ParameterizedTest
  @EnumSource(
      value = JobStatus.class,
      names = {"CLOSED", "COMPLETED", "CANCELED"})
  @DisplayName("[JOB-02] (E-04) CLOSED·COMPLETED·CANCELED 공고의 사진을 지우면 409 INVALID_STATE다")
  void deleteFromUneditableIsConflict(JobStatus status) {
    locked(status, TODAY.plusDays(10));
    when(mapper.findFileOfJob(JOB_ID, FILE_ID))
        .thenReturn(new JobFileRow(FILE_ID, JOB_ID, "s", "image/png"));

    assertThatThrownBy(() -> service.deleteFile(JOB_ID, FILE_ID, POSTER_ID))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.INVALID_STATE));
    verify(mapper, never()).deleteFile(any());
  }

  @Test
  @DisplayName("[JOB-02] (E-04) 진행 중 지원이 있다고 답하는 대역과 OPEN 공고에 올리면 OPEN을 유지한다")
  void openJobWithActiveApplicationStaysOpen() {
    locked(JobStatus.OPEN, TODAY.plusDays(10));
    when(checker.hasActiveApplication(JOB_ID)).thenReturn(true);
    stubValidAndStore();

    service.addFile(JOB_ID, POSTER_ID, FILE);

    verify(mapper).updateStatus(JOB_ID, JobStatus.OPEN, null, NOW);
    verify(memberService, never()).lockForShare(any());
  }

  @Test
  @DisplayName("[JOB-02] (E-04) 진행 중 지원이 없는 OPEN 공고에 올리면 PENDING으로 바꾼다")
  void openJobWithoutActiveApplicationBecomesPending() {
    locked(JobStatus.OPEN, TODAY.plusDays(10));
    when(mapper.findWorkDates(JOB_ID)).thenReturn(List.of(TODAY.plusDays(10)));
    stubValidAndStore();

    service.addFile(JOB_ID, POSTER_ID, FILE);

    verify(mapper).updateStatus(JOB_ID, JobStatus.PENDING, null, NOW);
  }

  @Test
  @DisplayName("[JOB-02] (E-04) 첫 작업일이 오늘인 OPEN 공고(진행 중 지원 없음)에 올리면 400 workDates이고 저장하지 않는다")
  void firstWorkDateTodayRejectsUpload() {
    locked(JobStatus.OPEN, TODAY);
    when(mapper.findWorkDates(JOB_ID)).thenReturn(List.of(TODAY));
    stubValidAndStore();

    assertWorkDatesRejected();

    verify(fileStorage, never()).store(any());
    verify(mapper, never()).insertFile(any(JobPostFile.class));
  }

  @Test
  @DisplayName("[JOB-02] 첫 작업일이 오늘인 OPEN 공고에 gif 파일을 올리면 400 workDates다(작업일 재검사가 파일 검사보다 먼저)")
  void workDatesBeforeFileCheck() {
    locked(JobStatus.OPEN, TODAY);
    when(mapper.findWorkDates(JOB_ID)).thenReturn(List.of(TODAY));
    when(fileStorage.validate(FILE)).thenThrow(new BusinessException(ErrorCode.FILE_INVALID));

    assertWorkDatesRejected();

    verify(fileStorage, never()).validate(any());
  }

  private void assertWorkDatesRejected() {
    assertThatThrownBy(() -> service.addFile(JOB_ID, POSTER_ID, FILE))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> {
              assertThat(e.errorCode()).isEqualTo(ErrorCode.INVALID_INPUT);
              assertThat(e.fieldErrors()).extracting("field").containsExactly("workDates");
            });
  }

  private void stubValidAndStore() {
    ValidatedFile validated = mock(ValidatedFile.class);
    when(fileStorage.validate(FILE)).thenReturn(validated);
    when(fileStorage.store(validated)).thenReturn(new StoredFile("a.png", "uuid", "image/png", 1));
  }

  private void locked(JobStatus status, LocalDate firstWorkDate) {
    JobPost post = mock(JobPost.class);
    when(post.getId()).thenReturn(JOB_ID);
    when(post.getPosterId()).thenReturn(POSTER_ID);
    when(post.getStatus()).thenReturn(status);
    when(post.getFirstWorkDate()).thenReturn(firstWorkDate);
    when(mapper.findPostForUpdate(JOB_ID)).thenReturn(post);
  }
}
