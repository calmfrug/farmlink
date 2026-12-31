package com.farmlink.job;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.common.file.FileStorage;
import com.farmlink.common.file.StoredFile;
import com.farmlink.common.file.ValidatedFile;
import com.farmlink.job.dto.JobFileItem;
import com.farmlink.job.service.JobFileService;
import com.farmlink.job.service.JobService;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

class JobFileServiceConcurrencyTest {

  private static final int MAX_CONCURRENT_UPLOADS = 20;
  private static final long JOB_ID = 5L;
  private static final long POSTER_ID = 7L;
  private static final long STRANGER_ID = 8L;
  private static final int MEMBER_UPLOAD_CAP = 2;
  private static final MockMultipartFile FILE =
      new MockMultipartFile("file", "a.png", "image/png", new byte[] {1});

  private static final StoredFile STORED = new StoredFile("a.png", "uuid", "image/png", 1);
  private static final JobFileItem ITEM = new JobFileItem(9L, "a.png", "image/png", 1);

  private final JobService jobService = mock(JobService.class);
  private final FileStorage fileStorage = mock(FileStorage.class);
  private final JobFileService fileService = new JobFileService(jobService, fileStorage);
  private final ValidatedFile validated = mock(ValidatedFile.class);

  @BeforeEach
  void setUp() {
    doReturn(STORED).when(fileStorage).store(validated);
    doReturn(ITEM).when(jobService).addFile(any(), any(), eq(STORED));
  }

  @Test
  @DisplayName("동시 업로드가 20건으로 차면 21번째는 기다리지 않고 503이며 validate와 addFile을 부르지 않는다")
  void rejectsUploadOverCapWithoutWaiting() throws Exception {
    CountDownLatch entered = new CountDownLatch(MAX_CONCURRENT_UPLOADS);
    CountDownLatch release = new CountDownLatch(1);
    AtomicInteger validates = holdValidate(entered, release);
    ExecutorService pool = Executors.newFixedThreadPool(MAX_CONCURRENT_UPLOADS + 1);
    try {
      List<Future<?>> held = new ArrayList<>();
      for (int i = 0; i < MAX_CONCURRENT_UPLOADS; i++) {
        long memberId = 1000L + i;
        held.add(pool.submit(() -> fileService.addFile(JOB_ID, memberId, FILE)));
      }
      assertThat(entered.await(2, TimeUnit.SECONDS)).isTrue();

      assertThatThrownBy(() -> fileService.addFile(JOB_ID, POSTER_ID, FILE))
          .isInstanceOfSatisfying(
              BusinessException.class,
              e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.SERVICE_UNAVAILABLE));

      assertThat(validates.get()).isEqualTo(MAX_CONCURRENT_UPLOADS);
      verify(jobService, never()).addFile(any(), any(), any());

      release.countDown();
      for (Future<?> future : held) {
        assertThat(future.get(2, TimeUnit.SECONDS)).isEqualTo(ITEM);
      }

      assertThatCode(() -> fileService.addFile(JOB_ID, POSTER_ID, FILE)).doesNotThrowAnyException();
      verify(jobService, times(MAX_CONCURRENT_UPLOADS + 1)).addFile(eq(JOB_ID), any(), eq(STORED));
      verify(jobService).addFile(JOB_ID, POSTER_ID, STORED);
    } finally {
      release.countDown();
      pool.shutdownNow();
    }
  }

  @Test
  @DisplayName("차례가 꽉 찼어도 권한 없는 회원의 업로드는 403 FORBIDDEN이고 validate를 부르지 않는다")
  void forbiddenMemberIsRejectedBeforeCap() throws Exception {
    CountDownLatch entered = new CountDownLatch(MAX_CONCURRENT_UPLOADS);
    CountDownLatch release = new CountDownLatch(1);
    AtomicInteger validates = holdValidate(entered, release);
    doThrow(new BusinessException(ErrorCode.FORBIDDEN))
        .when(jobService)
        .precheckAddFile(eq(JOB_ID), eq(STRANGER_ID), anyLong());
    ExecutorService pool = Executors.newFixedThreadPool(MAX_CONCURRENT_UPLOADS + 1);
    try {
      List<Future<?>> held = new ArrayList<>();
      for (int i = 0; i < MAX_CONCURRENT_UPLOADS; i++) {
        long memberId = 1000L + i;
        held.add(pool.submit(() -> fileService.addFile(JOB_ID, memberId, FILE)));
      }
      assertThat(entered.await(2, TimeUnit.SECONDS)).isTrue();

      assertThatThrownBy(() -> fileService.addFile(JOB_ID, STRANGER_ID, FILE))
          .isInstanceOfSatisfying(
              BusinessException.class,
              e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.FORBIDDEN));

      assertThat(validates.get()).isEqualTo(MAX_CONCURRENT_UPLOADS);
      verify(jobService, never()).addFile(any(), any(), any());

      release.countDown();
      for (Future<?> future : held) {
        assertThat(future.get(2, TimeUnit.SECONDS)).isEqualTo(ITEM);
      }
    } finally {
      release.countDown();
      pool.shutdownNow();
    }
  }

  @Test
  @DisplayName("validate가 예외로 끝나도 20번 넘게 반복한 뒤 업로드가 성공한다")
  void releasesCapWhenValidateThrows() {
    doThrow(new IllegalStateException("검증 실패")).when(fileStorage).validate(FILE);

    for (int i = 0; i < MAX_CONCURRENT_UPLOADS + 1; i++) {
      assertThatThrownBy(() -> fileService.addFile(JOB_ID, POSTER_ID, FILE))
          .isInstanceOf(IllegalStateException.class);
    }

    doReturn(validated).when(fileStorage).validate(FILE);

    assertThatCode(() -> fileService.addFile(JOB_ID, POSTER_ID, FILE)).doesNotThrowAnyException();
  }

  @Test
  @DisplayName("addFile이 예외로 끝나도 20번 넘게 반복한 뒤 업로드가 성공한다")
  void releasesCapWhenAddFileThrows() {
    doReturn(validated).when(fileStorage).validate(FILE);
    doThrow(new IllegalStateException("저장 실패")).when(jobService).addFile(JOB_ID, POSTER_ID, STORED);

    for (int i = 0; i < MAX_CONCURRENT_UPLOADS + 1; i++) {
      assertThatThrownBy(() -> fileService.addFile(JOB_ID, POSTER_ID, FILE))
          .isInstanceOf(IllegalStateException.class);
    }

    doReturn(ITEM).when(jobService).addFile(JOB_ID, POSTER_ID, STORED);

    assertThatCode(() -> fileService.addFile(JOB_ID, POSTER_ID, FILE)).doesNotThrowAnyException();
  }

  @Test
  @DisplayName("validate가 Error를 던져도 20번 넘게 반복한 뒤 업로드가 성공한다")
  void releasesCapWhenValidateThrowsError() {
    doThrow(new AssertionError("치명적 오류")).when(fileStorage).validate(FILE);

    for (int i = 0; i < MAX_CONCURRENT_UPLOADS + 1; i++) {
      assertThatThrownBy(() -> fileService.addFile(JOB_ID, POSTER_ID, FILE))
          .isInstanceOf(AssertionError.class);
    }

    doReturn(validated).when(fileStorage).validate(FILE);

    assertThatCode(() -> fileService.addFile(JOB_ID, POSTER_ID, FILE)).doesNotThrowAnyException();
  }

  @Test
  @DisplayName("거절된 업로드 뒤에도 상한은 21로 늘지 않아 다음 요청도 503이다")
  void rejectedUploadDoesNotIncreaseCap() throws Exception {
    CountDownLatch entered = new CountDownLatch(MAX_CONCURRENT_UPLOADS);
    CountDownLatch release = new CountDownLatch(1);
    AtomicInteger validates = holdValidate(entered, release);
    ExecutorService pool = Executors.newFixedThreadPool(MAX_CONCURRENT_UPLOADS + 1);
    try {
      List<Future<?>> held = new ArrayList<>();
      for (int i = 0; i < MAX_CONCURRENT_UPLOADS; i++) {
        long memberId = 1000L + i;
        held.add(pool.submit(() -> fileService.addFile(JOB_ID, memberId, FILE)));
      }
      assertThat(entered.await(2, TimeUnit.SECONDS)).isTrue();

      assertThatThrownBy(() -> fileService.addFile(JOB_ID, POSTER_ID, FILE))
          .isInstanceOfSatisfying(
              BusinessException.class,
              e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.SERVICE_UNAVAILABLE));
      assertThatThrownBy(() -> fileService.addFile(JOB_ID, POSTER_ID, FILE))
          .isInstanceOfSatisfying(
              BusinessException.class,
              e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.SERVICE_UNAVAILABLE));

      assertThat(validates.get()).isEqualTo(MAX_CONCURRENT_UPLOADS);

      release.countDown();
      for (Future<?> future : held) {
        assertThat(future.get(2, TimeUnit.SECONDS)).isEqualTo(ITEM);
      }
    } finally {
      release.countDown();
      pool.shutdownNow();
    }
  }

  @Test
  @DisplayName("같은 회원이 동시에 2건을 처리 중이면 3번째 업로드는 429 TOO_MANY_UPLOADS이고 validate를 부르지 않는다")
  void rejectsThirdConcurrentUploadOfSameMember() throws Exception {
    CountDownLatch entered = new CountDownLatch(MEMBER_UPLOAD_CAP);
    CountDownLatch release = new CountDownLatch(1);
    AtomicInteger validates = holdFirstValidate(MEMBER_UPLOAD_CAP, entered, release);
    ExecutorService pool = Executors.newFixedThreadPool(MEMBER_UPLOAD_CAP);
    try {
      List<Future<?>> held = new ArrayList<>();
      for (int i = 0; i < MEMBER_UPLOAD_CAP; i++) {
        held.add(pool.submit(() -> fileService.addFile(JOB_ID, POSTER_ID, FILE)));
      }
      assertThat(entered.await(2, TimeUnit.SECONDS)).isTrue();

      assertThatThrownBy(() -> fileService.addFile(JOB_ID, POSTER_ID, FILE))
          .isInstanceOfSatisfying(
              BusinessException.class,
              e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.TOO_MANY_UPLOADS));

      assertThat(validates.get()).isEqualTo(MEMBER_UPLOAD_CAP);
      verify(jobService, never()).addFile(any(), any(), any());

      release.countDown();
      for (Future<?> future : held) {
        assertThat(future.get(2, TimeUnit.SECONDS)).isEqualTo(ITEM);
      }
    } finally {
      release.countDown();
      pool.shutdownNow();
    }
  }

  @Test
  @DisplayName("한 회원이 2건을 처리 중이어도 다른 회원의 업로드는 성공한다")
  void otherMemberSucceedsWhileOneMemberIsAtCap() throws Exception {
    CountDownLatch entered = new CountDownLatch(MEMBER_UPLOAD_CAP);
    CountDownLatch release = new CountDownLatch(1);
    holdFirstValidate(MEMBER_UPLOAD_CAP, entered, release);
    ExecutorService pool = Executors.newFixedThreadPool(MEMBER_UPLOAD_CAP);
    try {
      List<Future<?>> held = new ArrayList<>();
      for (int i = 0; i < MEMBER_UPLOAD_CAP; i++) {
        held.add(pool.submit(() -> fileService.addFile(JOB_ID, POSTER_ID, FILE)));
      }
      assertThat(entered.await(2, TimeUnit.SECONDS)).isTrue();

      assertThatCode(() -> fileService.addFile(JOB_ID, STRANGER_ID, FILE))
          .doesNotThrowAnyException();
      verify(jobService).addFile(JOB_ID, STRANGER_ID, STORED);

      release.countDown();
      for (Future<?> future : held) {
        assertThat(future.get(2, TimeUnit.SECONDS)).isEqualTo(ITEM);
      }
    } finally {
      release.countDown();
      pool.shutdownNow();
    }
  }

  @Test
  @DisplayName("회원별 상한에 걸린 요청은 전체 자리를 쓰지 않아 다른 회원들이 남은 18건을 채우고 그다음이 503이다")
  void memberCapRejectionsDoNotConsumeGlobalPermits() throws Exception {
    int remaining = MAX_CONCURRENT_UPLOADS - MEMBER_UPLOAD_CAP;
    AtomicInteger validates = new AtomicInteger();
    CountDownLatch firstEntered = new CountDownLatch(MEMBER_UPLOAD_CAP);
    CountDownLatch allEntered = new CountDownLatch(MAX_CONCURRENT_UPLOADS);
    CountDownLatch release = new CountDownLatch(1);
    doAnswer(
            invocation -> {
              int count = validates.incrementAndGet();
              if (count <= MEMBER_UPLOAD_CAP) {
                firstEntered.countDown();
              }
              allEntered.countDown();
              await(release);
              return validated;
            })
        .when(fileStorage)
        .validate(FILE);
    ExecutorService pool = Executors.newFixedThreadPool(MAX_CONCURRENT_UPLOADS);
    try {
      List<Future<?>> held = new ArrayList<>();
      for (int i = 0; i < MEMBER_UPLOAD_CAP; i++) {
        held.add(pool.submit(() -> fileService.addFile(JOB_ID, POSTER_ID, FILE)));
      }
      assertThat(firstEntered.await(2, TimeUnit.SECONDS)).isTrue();

      for (int i = 0; i < 5; i++) {
        assertThatThrownBy(() -> fileService.addFile(JOB_ID, POSTER_ID, FILE))
            .isInstanceOfSatisfying(
                BusinessException.class,
                e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.TOO_MANY_UPLOADS));
      }

      for (int i = 0; i < remaining; i++) {
        long memberId = 2000L + i;
        held.add(pool.submit(() -> fileService.addFile(JOB_ID, memberId, FILE)));
      }
      assertThat(allEntered.await(2, TimeUnit.SECONDS)).isTrue();
      assertThat(validates.get()).isEqualTo(MAX_CONCURRENT_UPLOADS);

      long extraMember = 3000L;
      assertThatThrownBy(() -> fileService.addFile(JOB_ID, extraMember, FILE))
          .isInstanceOfSatisfying(
              BusinessException.class,
              e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.SERVICE_UNAVAILABLE));
      assertThat(validates.get()).isEqualTo(MAX_CONCURRENT_UPLOADS);

      release.countDown();
      for (Future<?> future : held) {
        assertThat(future.get(2, TimeUnit.SECONDS)).isEqualTo(ITEM);
      }
    } finally {
      release.countDown();
      pool.shutdownNow();
    }
  }

  @Test
  @DisplayName("회원별 상한 거절을 여러 번 한 뒤 처리 중이던 2건이 끝나면 같은 회원이 다시 2건을 올리고 3번째는 429 TOO_MANY_UPLOADS다")
  void memberSlotsAreReusableAfterRepeatedRejections() throws Exception {
    CountDownLatch firstEntered = new CountDownLatch(MEMBER_UPLOAD_CAP);
    CountDownLatch firstRelease = new CountDownLatch(1);
    holdFirstValidate(MEMBER_UPLOAD_CAP, firstEntered, firstRelease);
    ExecutorService pool = Executors.newFixedThreadPool(MEMBER_UPLOAD_CAP);
    try {
      List<Future<?>> held = new ArrayList<>();
      for (int i = 0; i < MEMBER_UPLOAD_CAP; i++) {
        held.add(pool.submit(() -> fileService.addFile(JOB_ID, POSTER_ID, FILE)));
      }
      assertThat(firstEntered.await(2, TimeUnit.SECONDS)).isTrue();
      for (int i = 0; i < 5; i++) {
        assertThatThrownBy(() -> fileService.addFile(JOB_ID, POSTER_ID, FILE))
            .isInstanceOfSatisfying(
                BusinessException.class,
                e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.TOO_MANY_UPLOADS));
      }
      firstRelease.countDown();
      for (Future<?> future : held) {
        assertThat(future.get(2, TimeUnit.SECONDS)).isEqualTo(ITEM);
      }

      CountDownLatch secondEntered = new CountDownLatch(MEMBER_UPLOAD_CAP);
      CountDownLatch secondRelease = new CountDownLatch(1);
      holdFirstValidate(MEMBER_UPLOAD_CAP, secondEntered, secondRelease);
      List<Future<?>> secondHeld = new ArrayList<>();
      for (int i = 0; i < MEMBER_UPLOAD_CAP; i++) {
        secondHeld.add(pool.submit(() -> fileService.addFile(JOB_ID, POSTER_ID, FILE)));
      }
      assertThat(secondEntered.await(2, TimeUnit.SECONDS)).isTrue();

      assertThatThrownBy(() -> fileService.addFile(JOB_ID, POSTER_ID, FILE))
          .isInstanceOfSatisfying(
              BusinessException.class,
              e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.TOO_MANY_UPLOADS));

      secondRelease.countDown();
      for (Future<?> future : secondHeld) {
        assertThat(future.get(2, TimeUnit.SECONDS)).isEqualTo(ITEM);
      }
    } finally {
      firstRelease.countDown();
      pool.shutdownNow();
    }
  }

  @Test
  @DisplayName("전체 상한에서 거절된 회원은 자리가 나면 다시 2건을 올리고 3번째는 429 TOO_MANY_UPLOADS다")
  void globalCapRejectionReturnsMemberSlot() throws Exception {
    CountDownLatch entered = new CountDownLatch(MAX_CONCURRENT_UPLOADS);
    CountDownLatch release = new CountDownLatch(1);
    holdFirstValidate(MAX_CONCURRENT_UPLOADS, entered, release);
    ExecutorService pool = Executors.newFixedThreadPool(MAX_CONCURRENT_UPLOADS);
    try {
      List<Future<?>> held = new ArrayList<>();
      for (int i = 0; i < MAX_CONCURRENT_UPLOADS; i++) {
        long memberId = 1000L + i;
        held.add(pool.submit(() -> fileService.addFile(JOB_ID, memberId, FILE)));
      }
      assertThat(entered.await(2, TimeUnit.SECONDS)).isTrue();

      assertThatThrownBy(() -> fileService.addFile(JOB_ID, POSTER_ID, FILE))
          .isInstanceOfSatisfying(
              BusinessException.class,
              e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.SERVICE_UNAVAILABLE));

      release.countDown();
      for (Future<?> future : held) {
        assertThat(future.get(2, TimeUnit.SECONDS)).isEqualTo(ITEM);
      }

      CountDownLatch secondEntered = new CountDownLatch(MEMBER_UPLOAD_CAP);
      CountDownLatch secondRelease = new CountDownLatch(1);
      holdFirstValidate(MEMBER_UPLOAD_CAP, secondEntered, secondRelease);
      List<Future<?>> secondHeld = new ArrayList<>();
      for (int i = 0; i < MEMBER_UPLOAD_CAP; i++) {
        secondHeld.add(pool.submit(() -> fileService.addFile(JOB_ID, POSTER_ID, FILE)));
      }
      assertThat(secondEntered.await(2, TimeUnit.SECONDS)).isTrue();

      assertThatThrownBy(() -> fileService.addFile(JOB_ID, POSTER_ID, FILE))
          .isInstanceOfSatisfying(
              BusinessException.class,
              e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.TOO_MANY_UPLOADS));

      secondRelease.countDown();
      for (Future<?> future : secondHeld) {
        assertThat(future.get(2, TimeUnit.SECONDS)).isEqualTo(ITEM);
      }
    } finally {
      release.countDown();
      pool.shutdownNow();
    }
  }

  @Test
  @DisplayName("한 회원의 10건이 동시에 시작해도 validate에는 2건만 들어가고 나머지 8건은 429 TOO_MANY_UPLOADS다")
  void concurrentRequestsOfSameMemberAllowOnlyTwoValidations() throws Exception {
    for (int round = 0; round < 20; round++) {
      long memberId = 5000L + round;
      AtomicInteger validates = new AtomicInteger();
      CountDownLatch start = new CountDownLatch(1);
      CountDownLatch entered = new CountDownLatch(MEMBER_UPLOAD_CAP);
      CountDownLatch rejected = new CountDownLatch(10 - MEMBER_UPLOAD_CAP);
      CountDownLatch release = new CountDownLatch(1);
      doAnswer(
              invocation -> {
                validates.incrementAndGet();
                entered.countDown();
                await(release);
                return validated;
              })
          .when(fileStorage)
          .validate(FILE);
      AtomicInteger arrived = new AtomicInteger();
      doAnswer(
              invocation -> {
                arrived.incrementAndGet();
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
                while (arrived.get() < 10 && System.nanoTime() < deadline) {
                  Thread.onSpinWait();
                }
                return null;
              })
          .when(jobService)
          .precheckAddFile(eq(JOB_ID), eq(memberId), anyLong());
      ExecutorService pool = Executors.newFixedThreadPool(10);
      try {
        List<Future<ErrorCode>> futures = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
          futures.add(
              pool.submit(() -> {
                start.await();
                try {
                  fileService.addFile(JOB_ID, memberId, FILE);
                  return null;
                } catch (BusinessException e) {
                  if (e.errorCode() == ErrorCode.TOO_MANY_UPLOADS) {
                    rejected.countDown();
                  }
                  return e.errorCode();
                }
              }));
        }
        start.countDown();
        assertThat(entered.await(2, TimeUnit.SECONDS)).isTrue();
        assertThat(arrived.get()).isEqualTo(10);
        boolean allRejected = rejected.await(2, TimeUnit.SECONDS);
        assertThat(allRejected).isTrue();
        assertThat(validates.get()).isEqualTo(MEMBER_UPLOAD_CAP);

        release.countDown();
        int success = 0;
        int tooManyUploads = 0;
        for (Future<ErrorCode> future : futures) {
          ErrorCode code = future.get(2, TimeUnit.SECONDS);
          if (code == null) {
            success++;
          } else if (code == ErrorCode.TOO_MANY_UPLOADS) {
            tooManyUploads++;
          }
        }
        assertThat(success).isEqualTo(MEMBER_UPLOAD_CAP);
        assertThat(tooManyUploads).isEqualTo(10 - MEMBER_UPLOAD_CAP);
        assertThat(validates.get()).isEqualTo(MEMBER_UPLOAD_CAP);
      } finally {
        release.countDown();
        pool.shutdownNow();
      }
    }
  }

  @Test
  @DisplayName("validate가 예외나 Error로 여러 번 끝나도 같은 회원이 다시 2건을 올리고 3번째는 429 TOO_MANY_UPLOADS다")
  void memberSlotsAreReleasedWhenValidateThrowsOrErrors() throws Exception {
    doThrow(new IllegalStateException("검증 실패")).when(fileStorage).validate(FILE);
    for (int i = 0; i < 5; i++) {
      assertThatThrownBy(() -> fileService.addFile(JOB_ID, POSTER_ID, FILE))
          .isInstanceOf(IllegalStateException.class);
    }
    doThrow(new AssertionError("치명적 오류")).when(fileStorage).validate(FILE);
    for (int i = 0; i < 5; i++) {
      assertThatThrownBy(() -> fileService.addFile(JOB_ID, POSTER_ID, FILE))
          .isInstanceOf(AssertionError.class);
    }

    CountDownLatch entered = new CountDownLatch(MEMBER_UPLOAD_CAP);
    CountDownLatch release = new CountDownLatch(1);
    holdFirstValidate(MEMBER_UPLOAD_CAP, entered, release);
    ExecutorService pool = Executors.newFixedThreadPool(MEMBER_UPLOAD_CAP);
    try {
      List<Future<?>> held = new ArrayList<>();
      for (int i = 0; i < MEMBER_UPLOAD_CAP; i++) {
        held.add(pool.submit(() -> fileService.addFile(JOB_ID, POSTER_ID, FILE)));
      }
      assertThat(entered.await(2, TimeUnit.SECONDS)).isTrue();

      assertThatThrownBy(() -> fileService.addFile(JOB_ID, POSTER_ID, FILE))
          .isInstanceOfSatisfying(
              BusinessException.class,
              e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.TOO_MANY_UPLOADS));

      release.countDown();
      for (Future<?> future : held) {
        assertThat(future.get(2, TimeUnit.SECONDS)).isEqualTo(ITEM);
      }
    } finally {
      release.countDown();
      pool.shutdownNow();
    }
  }

  private AtomicInteger holdValidate(CountDownLatch entered, CountDownLatch release) {
    AtomicInteger validates = new AtomicInteger();
    doAnswer(
            invocation -> {
              validates.incrementAndGet();
              entered.countDown();
              await(release);
              return validated;
            })
        .when(fileStorage)
        .validate(FILE);
    return validates;
  }

  private AtomicInteger holdFirstValidate(
      int heldCount, CountDownLatch entered, CountDownLatch release) {
    AtomicInteger validates = new AtomicInteger();
    doAnswer(
            invocation -> {
              int count = validates.incrementAndGet();
              if (count <= heldCount) {
                entered.countDown();
                await(release);
              }
              return validated;
            })
        .when(fileStorage)
        .validate(FILE);
    return validates;
  }

  private static void await(CountDownLatch latch) {
    try {
      if (!latch.await(2, TimeUnit.SECONDS)) {
        throw new IllegalStateException("대기 시간 초과");
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    }
  }
}
