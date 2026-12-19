package com.farmlink.job;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.common.file.FileStorage;
import com.farmlink.common.file.ValidatedFile;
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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

class JobFileServiceConcurrencyTest {

  private static final int MAX_CONCURRENT_UPLOADS = 20;
  private static final long JOB_ID = 5L;
  private static final long POSTER_ID = 7L;
  private static final long STRANGER_ID = 8L;
  private static final MockMultipartFile FILE =
      new MockMultipartFile("file", "a.png", "image/png", new byte[] {1});

  private final JobService jobService = mock(JobService.class);
  private final FileStorage fileStorage = mock(FileStorage.class);
  private final JobFileService fileService = new JobFileService(jobService, fileStorage);
  private final ValidatedFile validated = mock(ValidatedFile.class);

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
        held.add(pool.submit(() -> fileService.addFile(JOB_ID, POSTER_ID, FILE)));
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
        assertThat(future.get(2, TimeUnit.SECONDS)).isNull();
      }

      assertThatCode(() -> fileService.addFile(JOB_ID, POSTER_ID, FILE)).doesNotThrowAnyException();
      verify(jobService, times(MAX_CONCURRENT_UPLOADS + 1)).addFile(JOB_ID, POSTER_ID, validated);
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
        .precheckAddFile(JOB_ID, STRANGER_ID);
    ExecutorService pool = Executors.newFixedThreadPool(MAX_CONCURRENT_UPLOADS + 1);
    try {
      List<Future<?>> held = new ArrayList<>();
      for (int i = 0; i < MAX_CONCURRENT_UPLOADS; i++) {
        held.add(pool.submit(() -> fileService.addFile(JOB_ID, POSTER_ID, FILE)));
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
        assertThat(future.get(2, TimeUnit.SECONDS)).isNull();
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
    doThrow(new IllegalStateException("저장 실패"))
        .when(jobService)
        .addFile(JOB_ID, POSTER_ID, validated);

    for (int i = 0; i < MAX_CONCURRENT_UPLOADS + 1; i++) {
      assertThatThrownBy(() -> fileService.addFile(JOB_ID, POSTER_ID, FILE))
          .isInstanceOf(IllegalStateException.class);
    }

    doReturn(null).when(jobService).addFile(JOB_ID, POSTER_ID, validated);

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
        held.add(pool.submit(() -> fileService.addFile(JOB_ID, POSTER_ID, FILE)));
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
        assertThat(future.get(2, TimeUnit.SECONDS)).isNull();
      }
    } finally {
      release.countDown();
      pool.shutdownNow();
    }
  }

  private AtomicInteger holdValidate(CountDownLatch entered, CountDownLatch release) {
    AtomicInteger validates = new AtomicInteger();
    when(fileStorage.validate(FILE))
        .thenAnswer(invocation -> {
          validates.incrementAndGet();
          entered.countDown();
          await(release);
          return validated;
        });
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
