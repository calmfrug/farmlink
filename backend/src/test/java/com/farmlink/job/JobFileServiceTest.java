package com.farmlink.job;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.common.file.FileStorage;
import com.farmlink.common.file.StoredFile;
import com.farmlink.job.domain.JobFileRow;
import com.farmlink.job.domain.JobFileViewRow;
import com.farmlink.job.domain.JobPost;
import com.farmlink.job.domain.JobPostFile;
import com.farmlink.job.domain.JobStatus;
import com.farmlink.job.domain.JobViewRow;
import com.farmlink.job.dto.JobInputRules;
import com.farmlink.job.mapper.JobMapper;
import com.farmlink.job.service.ApplicationActivityChecker;
import com.farmlink.job.service.JobDetailConverter;
import com.farmlink.job.service.JobFileService;
import com.farmlink.job.service.JobService;
import com.farmlink.job.service.OfferActivityChecker;
import com.farmlink.member.domain.MemberLock;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.domain.MemberType;
import com.farmlink.member.service.MemberService;
import com.farmlink.notification.service.NotificationService;
import com.farmlink.support.ReportCheckers;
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
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.support.TransactionSynchronization;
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

  private static final StoredFile STORED = new StoredFile("a.png", "uuid", "image/png", 100);

  private final JobMapper mapper = mock(JobMapper.class);
  private final MemberService memberService = mock(MemberService.class);
  private final FileStorage fileStorage = mock(FileStorage.class);
  private final ApplicationActivityChecker checker = mock(ApplicationActivityChecker.class);
  private final OfferActivityChecker offerChecker = mock(OfferActivityChecker.class);
  private final ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);

  private JobService service;
  private JobFileService fileService;

  @BeforeEach
  @SuppressWarnings("unchecked")
  void setUp() {
    TransactionSynchronizationManager.initSynchronization();
    ObjectProvider<ApplicationActivityChecker> provider = mock(ObjectProvider.class);
    when(provider.getIfAvailable(any(Supplier.class))).thenReturn(checker);
    ObjectProvider<OfferActivityChecker> offerProvider = mock(ObjectProvider.class);
    when(offerProvider.getIfAvailable(any(Supplier.class))).thenReturn(offerChecker);
    service =
        new JobService(
            mapper,
            null,
            memberService,
            null,
            mock(JobDetailConverter.class),
            provider,
            offerProvider,
            ReportCheckers.none(),
            fileStorage,
            publisher,
            mock(NotificationService.class),
            CLOCK);
    fileService = new JobFileService(service, fileStorage);
    when(memberService.lockForShare(List.of(POSTER_ID), POSTER_ID))
        .thenReturn(List.of(new MemberLock(POSTER_ID, MemberType.USER, MemberStatus.ACTIVE)));
  }

  @AfterEach
  void tearDown() {
    TransactionSynchronizationManager.clearSynchronization();
  }

  @ParameterizedTest
  @EnumSource(
      value = JobStatus.class,
      names = {"CLOSED", "COMPLETED", "CANCELED", "HIDDEN"})
  @DisplayName(
      "[JOB-02] (E-04) CLOSED·COMPLETED·CANCELED·HIDDEN 공고에 올리면 409 INVALID_STATE이고 저장한 파일을 지운다")
  void uploadToUneditableIsConflict(JobStatus status) {
    locked(status, TODAY.plusDays(10));

    assertThatThrownBy(() -> service.addFile(JOB_ID, POSTER_ID, STORED))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.INVALID_STATE));
    verify(mapper, never()).insertFile(any(JobPostFile.class));
    completeWith(TransactionSynchronization.STATUS_ROLLED_BACK);
    verify(fileStorage).delete("uuid");
  }

  @ParameterizedTest
  @EnumSource(
      value = JobStatus.class,
      names = {"CLOSED", "COMPLETED", "CANCELED", "HIDDEN"})
  @DisplayName("[JOB-02] (E-04) CLOSED·COMPLETED·CANCELED·HIDDEN 공고의 사진을 지우면 409 INVALID_STATE다")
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
  @DisplayName("[JOB-02] (E-04) 진행 중 지원이 있다고 답하는 대역과 OPEN 공고에 올리면 사진만 저장하고 구인자 member를 잠그지 않는다")
  void openJobWithActiveApplicationKeepsOpen() {
    locked(JobStatus.OPEN, TODAY.plusDays(10));
    when(checker.hasActiveApplication(JOB_ID)).thenReturn(true);

    service.addFile(JOB_ID, POSTER_ID, STORED);

    verify(mapper).insertFile(any(JobPostFile.class));
    verify(memberService, never()).lockForShare(any(), any());
  }

  @Test
  @DisplayName(
      "[JOB-02] 진행 중 지원이 없는 OPEN 공고에 올려도 구인자 member 잠금이나 작업일 재검사 없이 job_post FOR UPDATE만 잡는다")
  void addFileLocksOnlyJobPost() {
    locked(JobStatus.OPEN, TODAY);

    service.addFile(JOB_ID, POSTER_ID, STORED);

    InOrder order = inOrder(mapper);
    order.verify(mapper).findPostForUpdate(JOB_ID);
    order.verify(mapper).insertFile(any(JobPostFile.class));
    verify(memberService, never()).lockForShare(any(), any());
    verify(mapper, never()).findWorkDates(any());
  }

  @Test
  @DisplayName(
      "[JOB-02] 잠그기 전에는 용량이 남았어도 잠근 뒤 회원의 사진 합계와 이 사진이 한도를 넘으면 409 PHOTO_QUOTA이고 저장한 파일을 지운다")
  void lockedRecheckRejectsOverQuota() {
    locked(JobStatus.OPEN, TODAY.plusDays(10));
    when(mapper.sumFileBytesByPoster(POSTER_ID))
        .thenReturn(JobInputRules.PHOTO_BYTES_PER_MEMBER_MAX - 99);

    assertThatThrownBy(() -> service.addFile(JOB_ID, POSTER_ID, STORED))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.PHOTO_QUOTA));
    verify(mapper, never()).insertFile(any(JobPostFile.class));
    completeWith(TransactionSynchronization.STATUS_ROLLED_BACK);
    verify(fileStorage).delete("uuid");
  }

  @Test
  @DisplayName(
      "[JOB-02] 잠금 없는 사전 확인에서 회원의 사진 합계와 요청 파일 크기가 한도를 넘으면 409 PHOTO_QUOTA이고 디스크를 보거나 사진을 검사하지 않는다")
  void precheckRejectsOverQuotaBeforeValidate() {
    when(mapper.findViewRow(JOB_ID))
        .thenReturn(viewRow(POSTER_ID, JobStatus.OPEN, MemberStatus.ACTIVE));
    when(mapper.sumFileBytesByPoster(POSTER_ID))
        .thenReturn(JobInputRules.PHOTO_BYTES_PER_MEMBER_MAX - 9);
    MockMultipartFile file = new MockMultipartFile("file", "a.png", "image/png", new byte[10]);

    assertThatThrownBy(() -> fileService.addFile(JOB_ID, POSTER_ID, file))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.PHOTO_QUOTA));
    verify(fileStorage, never()).lowOnSpace();
    verify(fileStorage, never()).validate(any());
    verify(mapper, never()).findPostForUpdate(any());
  }

  @Test
  @DisplayName("[JOB-02] 업로드 디렉터리의 남은 공간이 적으면 503 SERVICE_UNAVAILABLE이고 사진을 검사하거나 저장하지 않는다")
  void lowDiskRejectsUpload() {
    when(mapper.findViewRow(JOB_ID))
        .thenReturn(viewRow(POSTER_ID, JobStatus.OPEN, MemberStatus.ACTIVE));
    when(fileStorage.lowOnSpace()).thenReturn(true);
    MockMultipartFile file = new MockMultipartFile("file", "a.png", "image/png", new byte[10]);

    assertThatThrownBy(() -> fileService.addFile(JOB_ID, POSTER_ID, file))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.SERVICE_UNAVAILABLE));
    verify(fileStorage, never()).validate(any());
    verify(fileStorage, never()).store(any());
  }

  @Test
  @DisplayName("[JOB-02] 사진을 지워도 구인자 member 잠금이나 작업일 재검사 없이 job_post FOR UPDATE만 잡는다")
  void deleteFileLocksOnlyJobPost() {
    locked(JobStatus.OPEN, TODAY);
    when(mapper.findFileOfJob(JOB_ID, FILE_ID))
        .thenReturn(new JobFileRow(FILE_ID, JOB_ID, "s", "image/png"));

    service.deleteFile(JOB_ID, FILE_ID, POSTER_ID);

    InOrder order = inOrder(mapper);
    order.verify(mapper).findPostForUpdate(JOB_ID);
    order.verify(mapper).deleteFile(FILE_ID);
    verify(memberService, never()).lockForShare(any(), any());
    verify(mapper, never()).findWorkDates(any());
  }

  @Test
  @DisplayName("[JOB-02] 공개된 공고의 썸네일은 조회 한 번으로 권한을 확인하고, 가려진 공고일 때만 참여 여부를 더 묻는다")
  void thumbnailReadsOnce() {
    when(fileStorage.loadThumbnail("s")).thenReturn(new ByteArrayResource(new byte[] {1}));
    when(mapper.findFileViewRow(FILE_ID)).thenReturn(fileView(null));

    service.openThumbnail(FILE_ID, 99L, false);

    verify(mapper).findFileViewRow(FILE_ID);
    verifyNoMoreInteractions(mapper);

    when(mapper.findFileViewRow(FILE_ID)).thenReturn(fileView(NOW));
    when(mapper.existsBlindedAccess(JOB_ID, 99L)).thenReturn(true);

    service.openThumbnail(FILE_ID, 99L, false);

    verify(mapper).existsBlindedAccess(JOB_ID, 99L);
  }

  private static JobFileViewRow fileView(LocalDateTime blindedAt) {
    return new JobFileViewRow(
        FILE_ID,
        "s",
        "image/png",
        JOB_ID,
        POSTER_ID,
        JobStatus.OPEN,
        MemberStatus.ACTIVE,
        blindedAt);
  }

  @Test
  @DisplayName("[JOB-02] 롤백되면 방금 저장한 파일을 지운다")
  void rolledBackUploadDeletesStoredFile() {
    locked(JobStatus.OPEN, TODAY.plusDays(10));
    service.addFile(JOB_ID, POSTER_ID, STORED);

    completeWith(TransactionSynchronization.STATUS_ROLLED_BACK);

    verify(fileStorage).delete("uuid");
  }

  @Test
  @DisplayName("[JOB-02] 커밋 여부를 알 수 없으면(STATUS_UNKNOWN) 저장한 파일을 지우지 않는다")
  void unknownCompletionKeepsStoredFile() {
    locked(JobStatus.OPEN, TODAY.plusDays(10));
    service.addFile(JOB_ID, POSTER_ID, STORED);

    completeWith(TransactionSynchronization.STATUS_UNKNOWN);

    verify(fileStorage, never()).delete(any());
  }

  @Test
  @DisplayName("[JOB-02] lockOwnedForUpdate는 없는 공고에 404 NOT_FOUND다")
  void lockOfMissingJobIsNotFound() {
    assertLockFails(ErrorCode.NOT_FOUND);
  }

  @Test
  @DisplayName("[JOB-02] lockOwnedForUpdate는 조회할 수 없는 남의 공고에 404 NOT_FOUND다")
  void lockOfInvisibleOthersJobIsNotFound() {
    lockedOthers(JobStatus.HIDDEN);

    assertLockFails(ErrorCode.NOT_FOUND);
  }

  @Test
  @DisplayName("[JOB-02] lockOwnedForUpdate는 조회할 수 있는 남의 공고에 403 FORBIDDEN이다")
  void lockOfVisibleOthersJobIsForbidden() {
    lockedOthers(JobStatus.OPEN);

    assertLockFails(ErrorCode.FORBIDDEN);
  }

  @Test
  @DisplayName("[JOB-02] 사진을 올리면 고정 시계의 시각을 created_at으로 저장한다")
  void addFileRecordsFixedClockTime() {
    locked(JobStatus.OPEN, TODAY.plusDays(10));

    service.addFile(JOB_ID, POSTER_ID, STORED);

    ArgumentCaptor<JobPostFile> saved = ArgumentCaptor.forClass(JobPostFile.class);
    verify(mapper).insertFile(saved.capture());
    assertThat(saved.getValue().getCreatedAt()).isEqualTo(NOW);
  }

  @Test
  @DisplayName("[JOB-02] 구인자가 아닌 회원이 사진을 올리면 403 FORBIDDEN이고 저장한 파일을 지운다")
  void addFileByStrangerIsForbidden() {
    lockedOthers(JobStatus.OPEN);

    assertThatThrownBy(() -> service.addFile(JOB_ID, POSTER_ID, STORED))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.FORBIDDEN));

    verify(mapper, never()).insertFile(any(JobPostFile.class));
    completeWith(TransactionSynchronization.STATUS_ROLLED_BACK);
    verify(fileStorage).delete("uuid");
  }

  @Test
  @DisplayName("[JOB-02] 구인자가 아닌 회원이 사진을 지우면 403 FORBIDDEN이고 지우지 않는다")
  void deleteFileByStrangerIsForbidden() {
    lockedOthers(JobStatus.OPEN);

    assertThatThrownBy(() -> service.deleteFile(JOB_ID, FILE_ID, POSTER_ID))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.FORBIDDEN));

    verify(mapper, never()).deleteFile(any());
  }

  @Test
  @DisplayName("[JOB-02] 사전 확인은 없는 공고에 404 NOT_FOUND이고 잠금을 잡지 않는다")
  void precheckOfMissingJobIsNotFound() {
    when(mapper.findViewRow(JOB_ID)).thenReturn(null);

    assertThatThrownBy(() -> service.precheckAddFile(JOB_ID, POSTER_ID, 0L))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.NOT_FOUND));

    verify(mapper, never()).findPostForUpdate(any());
    verify(mapper, never()).findPostForShare(any());
  }

  @Test
  @DisplayName("[JOB-02] 사전 확인은 조회할 수 있는 남의 공고에 403 FORBIDDEN이고 잠금을 잡지 않는다")
  void precheckOfVisibleOthersJobIsForbidden() {
    when(mapper.findViewRow(JOB_ID))
        .thenReturn(viewRow(POSTER_ID + 1, JobStatus.OPEN, MemberStatus.ACTIVE));

    assertThatThrownBy(() -> service.precheckAddFile(JOB_ID, POSTER_ID, 0L))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.FORBIDDEN));

    verify(mapper, never()).findPostForUpdate(any());
    verify(mapper, never()).findPostForShare(any());
  }

  @Test
  @DisplayName("[JOB-02] 사전 확인은 조회할 수 없는 남의 공고에 404 NOT_FOUND다")
  void precheckOfInvisibleOthersJobIsNotFound() {
    when(mapper.findViewRow(JOB_ID))
        .thenReturn(viewRow(POSTER_ID + 1, JobStatus.HIDDEN, MemberStatus.ACTIVE));

    assertThatThrownBy(() -> service.precheckAddFile(JOB_ID, POSTER_ID, 0L))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.NOT_FOUND));
  }

  @Test
  @DisplayName("[JOB-02] 사전 확인은 수정할 수 없는 상태에 409 INVALID_STATE다")
  void precheckOfUneditableJobIsConflict() {
    when(mapper.findViewRow(JOB_ID))
        .thenReturn(viewRow(POSTER_ID, JobStatus.HIDDEN, MemberStatus.ACTIVE));

    assertThatThrownBy(() -> service.precheckAddFile(JOB_ID, POSTER_ID, 0L))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.INVALID_STATE));
  }

  @Test
  @DisplayName("[JOB-02] 사전 확인은 사진이 5장이면 400 FILE_INVALID다")
  void precheckOfFivePhotosIsFileInvalid() {
    when(mapper.findViewRow(JOB_ID))
        .thenReturn(viewRow(POSTER_ID, JobStatus.OPEN, MemberStatus.ACTIVE));
    when(mapper.countFiles(JOB_ID)).thenReturn(5);

    assertThatThrownBy(() -> service.precheckAddFile(JOB_ID, POSTER_ID, 0L))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.FILE_INVALID));
  }

  @Test
  @DisplayName("[JOB-02] 사전 확인은 findViewRow, countFiles, 회원 사진 합계만 읽고 잠금 읽기를 하지 않는다")
  void precheckUsesNoLockReads() {
    when(mapper.findViewRow(JOB_ID))
        .thenReturn(viewRow(POSTER_ID, JobStatus.OPEN, MemberStatus.ACTIVE));
    when(mapper.countFiles(JOB_ID)).thenReturn(0);

    service.precheckAddFile(JOB_ID, POSTER_ID, 0L);

    verify(mapper).findViewRow(JOB_ID);
    verify(mapper).countFiles(JOB_ID);
    verify(mapper).sumFileBytesByPoster(POSTER_ID);
    verify(mapper, never()).findPostForUpdate(any());
    verify(mapper, never()).findPostForShare(any());
    verify(checker, never()).hasActiveApplication(anyLong());
    verify(offerChecker, never()).hasOfferedOffer(anyLong());
  }

  @Test
  @DisplayName("[JOB-02] 구인자가 아닌 회원의 업로드는 validate를 부르기 전에 403 FORBIDDEN이다")
  void fileUploadByStrangerIsForbiddenBeforeValidate() {
    when(mapper.findViewRow(JOB_ID))
        .thenReturn(viewRow(POSTER_ID + 1, JobStatus.OPEN, MemberStatus.ACTIVE));

    assertThatThrownBy(() -> fileService.addFile(JOB_ID, POSTER_ID, FILE))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.FORBIDDEN));

    verify(fileStorage, never()).validate(any());
  }

  private void assertLockFails(ErrorCode expected) {
    assertThatThrownBy(() -> service.lockOwnedForUpdate(JOB_ID, POSTER_ID))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(expected));
  }

  private void completeWith(int status) {
    TransactionSynchronizationManager.getSynchronizations()
        .forEach(synchronization -> synchronization.afterCompletion(status));
  }

  private static JobViewRow viewRow(Long posterId, JobStatus status, MemberStatus posterStatus) {
    return new JobViewRow(
        JOB_ID, posterId, status, TODAY.plusDays(10), TODAY.plusDays(10), posterStatus, null);
  }

  private void lockedOthers(JobStatus status) {
    JobPost post = mock(JobPost.class);
    when(post.getPosterId()).thenReturn(POSTER_ID + 1);
    when(mapper.findPostForUpdate(JOB_ID)).thenReturn(post);
    when(mapper.findViewRow(JOB_ID))
        .thenReturn(
            new JobViewRow(
                JOB_ID,
                POSTER_ID + 1,
                status,
                TODAY.plusDays(10),
                TODAY.plusDays(10),
                MemberStatus.ACTIVE,
                null));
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
