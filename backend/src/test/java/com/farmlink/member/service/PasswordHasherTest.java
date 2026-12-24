package com.farmlink.member.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.member.PasswordHashProperties;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

class PasswordHasherTest {

  private final BlockingEncoder encoder = new BlockingEncoder();
  private final ExecutorService pool = Executors.newCachedThreadPool();

  @AfterEach
  void stop() {
    encoder.release.countDown();
    pool.shutdownNow();
  }

  @Test
  @DisplayName("[MEM-02] 차례를 기다린 해시 계산은 앞 계산이 끝난 뒤 실행되고 동시에 실행된 수는 설정값을 넘지 않는다")
  void waitsForTurn() throws Exception {
    PasswordHasher hasher = hasher(1, 1, Duration.ofSeconds(10));
    Future<Boolean> first = pool.submit(() -> hasher.matches("farm1234", "hash"));
    encoder.awaitEntered();
    AtomicReference<Thread> waiting = new AtomicReference<>();
    Future<String> second =
        pool.submit(() -> {
          waiting.set(Thread.currentThread());
          return hasher.encode("farm1234");
        });
    awaitWaiting(waiting);

    encoder.release.countDown();

    assertThat(first.get(2, TimeUnit.SECONDS)).isTrue();
    assertThat(second.get(2, TimeUnit.SECONDS)).isEqualTo("hash");
    assertThat(encoder.max.get()).isEqualTo(1);
  }

  @Test
  @DisplayName("[MEM-02] 정한 시간 안에 차례가 오지 않으면 503 SERVICE_UNAVAILABLE이고 계산하지 않는다")
  void rejectsAfterMaxWait() throws Exception {
    PasswordHasher hasher = hasher(1, 1, Duration.ofMillis(50));
    pool.submit(() -> hasher.matches("farm1234", "hash"));
    encoder.awaitEntered();

    assertUnavailable(() -> hasher.matches("farm1234", "hash"));

    assertThat(encoder.calls.get()).isEqualTo(1);
  }

  @Test
  @DisplayName("[MEM-02] 기다리는 수가 설정값에 이르면 기다리지 않고 바로 503 SERVICE_UNAVAILABLE이다")
  void rejectsAtOnceWhenQueueIsFull() throws Exception {
    PasswordHasher hasher = hasher(1, 1, Duration.ofSeconds(30));
    pool.submit(() -> hasher.matches("farm1234", "hash"));
    encoder.awaitEntered();
    AtomicReference<Thread> waiting = new AtomicReference<>();
    pool.submit(() -> {
      waiting.set(Thread.currentThread());
      return hasher.matches("farm1234", "hash");
    });
    awaitWaiting(waiting);

    Future<?> third =
        pool.submit(() -> assertUnavailable(() -> hasher.matches("farm1234", "hash")));

    third.get(2, TimeUnit.SECONDS);
  }

  @Test
  @DisplayName("[MEM-02] 자리가 없어 거절하거나 계산 중 예외가 나도 자리를 돌려줘 다음 계산이 실행된다")
  void releasesPermits() throws Exception {
    PasswordHasher hasher = hasher(1, 0, Duration.ZERO);
    Future<Boolean> first = pool.submit(() -> hasher.matches("farm1234", "hash"));
    encoder.awaitEntered();
    assertUnavailable(() -> hasher.encode("farm1234"));
    encoder.release.countDown();
    first.get(2, TimeUnit.SECONDS);
    encoder.failure = new IllegalStateException("실패");
    assertThatThrownBy(() -> hasher.encode("farm1234")).isSameAs(encoder.failure);
    encoder.failure = null;

    assertThat(hasher.encode("farm1234")).isEqualTo("hash");
  }

  @Test
  @DisplayName("[MEM-02] 차례를 기다리다 인터럽트되면 503 SERVICE_UNAVAILABLE이고 인터럽트 표시를 되살린다")
  void interruptedWhileWaiting() throws Exception {
    PasswordHasher hasher = hasher(1, 1, Duration.ofSeconds(30));
    pool.submit(() -> hasher.matches("farm1234", "hash"));
    encoder.awaitEntered();
    AtomicReference<Thread> waiting = new AtomicReference<>();
    Future<Boolean> interrupted =
        pool.submit(() -> {
          waiting.set(Thread.currentThread());
          assertUnavailable(() -> hasher.matches("farm1234", "hash"));
          return Thread.currentThread().isInterrupted();
        });
    awaitWaiting(waiting);

    waiting.get().interrupt();

    assertThat(interrupted.get(2, TimeUnit.SECONDS)).isTrue();
  }

  private PasswordHasher hasher(int maxConcurrent, int maxWaiting, Duration maxWait) {
    return new PasswordHasher(
        encoder, new PasswordHashProperties(maxConcurrent, maxWaiting, maxWait));
  }

  private static void assertUnavailable(ThrowingCallable call) {
    assertThatThrownBy(call)
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.SERVICE_UNAVAILABLE));
  }

  private static void awaitWaiting(AtomicReference<Thread> thread) {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
    while ((thread.get() == null || thread.get().getState() != Thread.State.TIMED_WAITING)
        && System.nanoTime() < deadline) {
      Thread.yield();
    }
    assertThat(thread.get().getState()).isEqualTo(Thread.State.TIMED_WAITING);
  }

  private static class BlockingEncoder implements PasswordEncoder {

    private final CountDownLatch entered = new CountDownLatch(1);
    private final CountDownLatch release = new CountDownLatch(1);
    private final AtomicInteger calls = new AtomicInteger();
    private final AtomicInteger active = new AtomicInteger();
    private final AtomicInteger max = new AtomicInteger();
    private volatile RuntimeException failure;

    @Override
    public String encode(CharSequence rawPassword) {
      run();
      return "hash";
    }

    @Override
    public boolean matches(CharSequence rawPassword, String encodedPassword) {
      run();
      return true;
    }

    private void run() {
      calls.incrementAndGet();
      max.accumulateAndGet(active.incrementAndGet(), Math::max);
      try {
        entered.countDown();
        release.await();
        if (failure != null) {
          throw failure;
        }
      } catch (InterruptedException e) {
        throw new IllegalStateException(e);
      } finally {
        active.decrementAndGet();
      }
    }

    private void awaitEntered() throws InterruptedException {
      assertThat(entered.await(2, TimeUnit.SECONDS)).isTrue();
    }
  }
}
