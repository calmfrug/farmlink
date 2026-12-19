package com.farmlink.common.file;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ThumbnailMakerTest {

  @Test
  @DisplayName("동시에 썸네일을 만드는 수가 2를 넘지 않고 차례를 얻지 못하면 빈 값이다")
  void limitsConcurrentMakes() throws Exception {
    CountDownLatch entered = new CountDownLatch(2);
    CountDownLatch release = new CountDownLatch(1);
    AtomicInteger active = new AtomicInteger();
    AtomicInteger max = new AtomicInteger();
    ThumbnailMaker maker =
        new ThumbnailMaker(Duration.ofMillis(150)) {
          @Override
          Optional<byte[]> create(byte[] content, String contentType) {
            int now = active.incrementAndGet();
            max.accumulateAndGet(now, Math::max);
            try {
              entered.countDown();
              await(release);
              return Optional.of(new byte[] {1});
            } finally {
              active.decrementAndGet();
            }
          }
        };
    ExecutorService pool = Executors.newFixedThreadPool(3);
    try {
      Future<Optional<byte[]>> first = pool.submit(() -> maker.make(new byte[] {1}, "image/png"));
      Future<Optional<byte[]>> second = pool.submit(() -> maker.make(new byte[] {1}, "image/png"));
      assertThat(entered.await(2, TimeUnit.SECONDS)).isTrue();

      Future<Optional<byte[]>> third = pool.submit(() -> maker.make(new byte[] {1}, "image/png"));

      assertThat(third.get(2, TimeUnit.SECONDS)).isEmpty();
      release.countDown();
      assertThat(first.get(2, TimeUnit.SECONDS)).isPresent();
      assertThat(second.get(2, TimeUnit.SECONDS)).isPresent();
      assertThat(max.get()).isEqualTo(2);
    } finally {
      release.countDown();
      pool.shutdownNow();
    }
  }

  @Test
  @DisplayName("차례를 기다리다 인터럽트되면 인터럽트 표시를 되살리고 빈 값이며 permit을 돌려주지 않는다")
  void interruptedWaitReturnsEmptyAndRestoresFlag() throws Exception {
    CountDownLatch entered = new CountDownLatch(2);
    CountDownLatch release = new CountDownLatch(1);
    CountDownLatch overCap = new CountDownLatch(1);
    AtomicInteger active = new AtomicInteger();
    AtomicInteger max = new AtomicInteger();
    ThumbnailMaker maker =
        new ThumbnailMaker(Duration.ofSeconds(10)) {
          @Override
          Optional<byte[]> create(byte[] content, String contentType) {
            int now = active.incrementAndGet();
            max.accumulateAndGet(now, Math::max);
            if (now > 2) overCap.countDown();
            try {
              entered.countDown();
              await(release);
              return Optional.of(new byte[] {1});
            } finally {
              active.decrementAndGet();
            }
          }
        };
    ExecutorService pool = Executors.newFixedThreadPool(3);
    try {
      Future<Optional<byte[]>> first = pool.submit(() -> maker.make(new byte[] {1}, "image/png"));
      Future<Optional<byte[]>> second = pool.submit(() -> maker.make(new byte[] {1}, "image/png"));
      assertThat(entered.await(2, TimeUnit.SECONDS)).isTrue();

      CountDownLatch waiting = new CountDownLatch(1);
      AtomicReference<Thread> waitingThread = new AtomicReference<>();
      Future<Boolean> interrupted =
          pool.submit(() -> {
            waitingThread.set(Thread.currentThread());
            waiting.countDown();
            Optional<byte[]> result = maker.make(new byte[] {1}, "image/png");
            return result.isEmpty() && Thread.currentThread().isInterrupted();
          });
      assertThat(waiting.await(2, TimeUnit.SECONDS)).isTrue();
      awaitWaiting(waitingThread.get());
      waitingThread.get().interrupt();

      assertThat(interrupted.get(2, TimeUnit.SECONDS)).isTrue();
      assertThat(max.get()).isEqualTo(2);

      Future<Optional<byte[]>> next = pool.submit(() -> maker.make(new byte[] {1}, "image/png"));
      assertThat(overCap.await(200, TimeUnit.MILLISECONDS)).isFalse();
      assertThat(max.get()).isEqualTo(2);

      release.countDown();
      assertThat(first.get(2, TimeUnit.SECONDS)).isPresent();
      assertThat(second.get(2, TimeUnit.SECONDS)).isPresent();
      assertThat(next.get(2, TimeUnit.SECONDS)).isPresent();
      assertThat(max.get()).isEqualTo(2);
      assertThat(maker.make(new byte[] {1}, "image/png")).isPresent();
    } finally {
      release.countDown();
      pool.shutdownNow();
    }
  }

  private static void awaitWaiting(Thread thread) {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
    while (thread.getState() != Thread.State.WAITING
        && thread.getState() != Thread.State.TIMED_WAITING
        && System.nanoTime() < deadline) {
      Thread.yield();
    }
    assertThat(thread.getState()).isIn(Thread.State.WAITING, Thread.State.TIMED_WAITING);
  }

  @Test
  @DisplayName("만들기가 예외로 끝나도 permit을 돌려준다")
  void releasesPermitWhenCreateThrows() {
    AtomicInteger calls = new AtomicInteger();
    ThumbnailMaker maker =
        new ThumbnailMaker(Duration.ofMillis(50)) {
          @Override
          Optional<byte[]> create(byte[] content, String contentType) {
            if (calls.incrementAndGet() <= 2) throw new IllegalStateException("실패");
            return Optional.of(new byte[] {1});
          }
        };

    for (int i = 0; i < 2; i++) {
      assertThatThrownBy(() -> maker.make(new byte[] {1}, "image/png"))
          .isInstanceOf(IllegalStateException.class);
    }

    assertThat(maker.make(new byte[] {1}, "image/png")).isPresent();
  }

  private static void await(CountDownLatch latch) {
    try {
      latch.await();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }
}
