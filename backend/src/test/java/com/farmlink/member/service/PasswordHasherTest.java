package com.farmlink.member.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.member.PasswordHashProperties;
import com.farmlink.member.PasswordHashProperties.Seats;
import com.farmlink.member.service.PasswordHasher.Lane;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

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
    Future<Boolean> first = pool.submit(() -> hasher.matches(Lane.LOGIN, "farm1234", "hash"));
    encoder.awaitEntered();
    Future<String> second = submitWaiting(hasher, 1, () -> hasher.encode(Lane.LOGIN, "farm1234"));

    encoder.release.countDown();

    assertThat(first.get(2, TimeUnit.SECONDS)).isTrue();
    assertThat(second.get(2, TimeUnit.SECONDS)).isEqualTo("hash");
    assertThat(encoder.max.get()).isEqualTo(1);
  }

  @ParameterizedTest
  @EnumSource(Lane.class)
  @DisplayName("[MEM-02] 정한 시간 안에 차례가 오지 않으면 503 SERVICE_UNAVAILABLE이고 계산하지 않는다")
  void rejectsAfterMaxWait(Lane lane) throws Exception {
    PasswordHasher hasher = hasher(1, 2, Duration.ofMillis(50));
    pool.submit(() -> hasher.matches(lane, "farm1234", "hash"));
    encoder.awaitEntered();

    Future<?> matching =
        pool.submit(() -> assertUnavailable(() -> hasher.matches(lane, "farm1234", "hash")));
    Future<?> encoding =
        pool.submit(() -> assertUnavailable(() -> hasher.encode(lane, "farm1234")));

    matching.get(10, TimeUnit.SECONDS);
    encoding.get(10, TimeUnit.SECONDS);
    assertThat(encoder.calls.get()).isEqualTo(1);
  }

  @Test
  @DisplayName("[MEM-02] 기다리는 수가 설정값에 이르면 기다리지 않고 바로 503 SERVICE_UNAVAILABLE이다")
  void rejectsAtOnceWhenQueueIsFull() throws Exception {
    PasswordHasher hasher = hasher(1, 1, Duration.ofSeconds(30));
    pool.submit(() -> hasher.matches(Lane.LOGIN, "farm1234", "hash"));
    encoder.awaitEntered();
    submitWaiting(hasher, 1, () -> hasher.matches(Lane.LOGIN, "farm1234", "hash"));

    Future<?> third =
        pool.submit(() -> assertUnavailable(() -> hasher.matches(Lane.LOGIN, "farm1234", "hash")));

    third.get(2, TimeUnit.SECONDS);
  }

  @Test
  @DisplayName("[MEM-02] 자리가 없어 거절하거나 계산 중 예외가 나도 자리를 돌려줘 다음 계산이 실행된다")
  void releasesPermits() throws Exception {
    PasswordHasher hasher = hasher(1, 0, Duration.ZERO);
    Future<Boolean> first = pool.submit(() -> hasher.matches(Lane.LOGIN, "farm1234", "hash"));
    encoder.awaitEntered();
    assertUnavailable(() -> hasher.encode(Lane.LOGIN, "farm1234"));
    encoder.release.countDown();
    first.get(2, TimeUnit.SECONDS);
    encoder.failure = new IllegalStateException("실패");
    assertThatThrownBy(() -> hasher.encode(Lane.LOGIN, "farm1234")).isSameAs(encoder.failure);
    encoder.failure = null;

    assertThat(hasher.encode(Lane.LOGIN, "farm1234")).isEqualTo("hash");
  }

  @Test
  @DisplayName("[MEM-02] 차례를 기다리다 인터럽트되면 503 SERVICE_UNAVAILABLE이고 인터럽트 표시를 되살린다")
  void interruptedWhileWaiting() throws Exception {
    PasswordHasher hasher = hasher(1, 1, Duration.ofSeconds(30));
    pool.submit(() -> hasher.matches(Lane.LOGIN, "farm1234", "hash"));
    encoder.awaitEntered();
    AtomicReference<Thread> waiting = new AtomicReference<>();
    Future<Boolean> interrupted =
        pool.submit(() -> {
          waiting.set(Thread.currentThread());
          assertUnavailable(() -> hasher.matches(Lane.LOGIN, "farm1234", "hash"));
          return Thread.currentThread().isInterrupted();
        });
    awaitWaiting(hasher, 1);

    waiting.get().interrupt();

    assertThat(interrupted.get(2, TimeUnit.SECONDS)).isTrue();
  }

  @Test
  @DisplayName("[MEM-02] 종류가 다른 해시 계산도 동시 실행 수를 함께 써서 앞 계산이 끝난 뒤 실행된다")
  void lanesShareRunningLimit() throws Exception {
    PasswordHasher hasher = hasher(1, 1, Duration.ofSeconds(10));
    Future<Boolean> login = pool.submit(() -> hasher.matches(Lane.LOGIN, "farm1234", "hash"));
    encoder.awaitEntered();
    Future<String> signup = submitWaiting(hasher, 1, () -> hasher.encode(Lane.SIGNUP, "farm1234"));

    encoder.release.countDown();

    assertThat(login.get(2, TimeUnit.SECONDS)).isTrue();
    assertThat(signup.get(2, TimeUnit.SECONDS)).isEqualTo("hash");
    assertThat(encoder.max.get()).isEqualTo(1);
  }

  @Test
  @DisplayName("[MEM-02] 종류가 달라도 차례는 먼저 기다린 순서로 온다")
  void lanesKeepArrivalOrder() throws Exception {
    PasswordHasher hasher = hasher(1, 1, Duration.ofSeconds(10));
    pool.submit(() -> hasher.matches(Lane.LOGIN, "first", "hash"));
    encoder.awaitEntered();
    Future<String> second = submitWaiting(hasher, 1, () -> hasher.encode(Lane.SIGNED_IN, "second"));
    Future<String> third = submitWaiting(hasher, 2, () -> hasher.encode(Lane.LOGIN, "third"));
    Future<String> fourth = submitWaiting(hasher, 3, () -> hasher.encode(Lane.SIGNUP, "fourth"));

    encoder.release.countDown();

    for (Future<String> done : List.of(second, third, fourth)) {
      done.get(2, TimeUnit.SECONDS);
    }
    assertThat(encoder.order).containsExactly("first", "second", "third", "fourth");
  }

  @ParameterizedTest
  @EnumSource(Lane.class)
  @DisplayName("[MEM-02] 한 종류의 자리가 가득 차면 그 종류만 바로 503이고 다른 종류의 해시 계산은 자리를 얻어 실행된다")
  void fullLaneDoesNotRejectOtherLanes(Lane full) throws Exception {
    PasswordHasher hasher = hasher(1, 1, Duration.ofSeconds(30));
    Future<Boolean> running = pool.submit(() -> hasher.matches(full, "farm1234", "hash"));
    encoder.awaitEntered();
    Future<Boolean> waiting =
        submitWaiting(hasher, 1, () -> hasher.matches(full, "farm1234", "hash"));
    Future<?> rejected =
        pool.submit(() -> assertUnavailable(() -> hasher.matches(full, "farm1234", "hash")));
    rejected.get(2, TimeUnit.SECONDS);
    List<Future<String>> others = new ArrayList<>();
    for (Lane other : Lane.values()) {
      if (other != full) {
        others.add(
            submitWaiting(hasher, others.size() + 2, () -> hasher.encode(other, "farm1234")));
      }
    }

    encoder.release.countDown();

    for (Future<String> other : others) {
      assertThat(other.get(2, TimeUnit.SECONDS)).isEqualTo("hash");
    }
    assertThat(running.get(2, TimeUnit.SECONDS)).isTrue();
    assertThat(waiting.get(2, TimeUnit.SECONDS)).isTrue();
  }

  @ParameterizedTest
  @CsvSource({"LOGIN, 3", "SIGNUP, 2", "SIGNED_IN, 1"})
  @DisplayName("[MEM-02] 종류마다 제 자리 수까지만 받고 그다음 요청은 바로 503 SERVICE_UNAVAILABLE이다")
  void eachLaneAdmitsItsOwnSeats(Lane lane, int seats) throws Exception {
    PasswordHasher hasher =
        new PasswordHasher(
            encoder, new PasswordHashProperties(1, new Seats(3, 2, 1), Duration.ofSeconds(30)));
    List<Future<Boolean>> admitted = new ArrayList<>();
    admitted.add(pool.submit(() -> hasher.matches(lane, "farm1234", "hash")));
    encoder.awaitEntered();
    while (admitted.size() < seats) {
      admitted.add(
          submitWaiting(hasher, admitted.size(), () -> hasher.matches(lane, "farm1234", "hash")));
    }

    Future<?> next =
        pool.submit(() -> assertUnavailable(() -> hasher.matches(lane, "farm1234", "hash")));

    next.get(2, TimeUnit.SECONDS);
    encoder.release.countDown();
    for (Future<Boolean> hashed : admitted) {
      assertThat(hashed.get(2, TimeUnit.SECONDS)).isTrue();
    }
  }

  @Test
  @DisplayName("[MEM-02] 차례를 주는 세마포어는 공정 모드라 늦게 온 요청이 기다리던 요청을 앞지르지 않는다")
  void turnsAreFair() {
    PasswordHasher hasher = hasher(1, 1, Duration.ZERO);

    Semaphore running = (Semaphore) ReflectionTestUtils.getField(hasher, "running");

    assertThat(running.isFair()).isTrue();
  }

  private PasswordHasher hasher(int maxConcurrent, int maxWaiting, Duration maxWait) {
    int seats = maxConcurrent + maxWaiting;
    return new PasswordHasher(
        encoder,
        new PasswordHashProperties(maxConcurrent, new Seats(seats, seats, seats), maxWait));
  }

  private <T> Future<T> submitWaiting(PasswordHasher hasher, int waiting, Callable<T> hashing) {
    Future<T> result = pool.submit(hashing);
    awaitWaiting(hasher, waiting);
    return result;
  }

  private static void assertUnavailable(ThrowingCallable call) {
    assertThatThrownBy(call)
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.SERVICE_UNAVAILABLE));
  }

  private static void awaitWaiting(PasswordHasher hasher, int waiting) {
    Semaphore running = (Semaphore) ReflectionTestUtils.getField(hasher, "running");
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
    while (running.getQueueLength() != waiting && System.nanoTime() < deadline) {
      Thread.yield();
    }
    assertThat(running.getQueueLength()).isEqualTo(waiting);
  }

  private static class BlockingEncoder implements PasswordEncoder {

    private final CountDownLatch entered = new CountDownLatch(1);
    private final CountDownLatch release = new CountDownLatch(1);
    private final AtomicInteger calls = new AtomicInteger();
    private final AtomicInteger active = new AtomicInteger();
    private final AtomicInteger max = new AtomicInteger();
    private final List<String> order = new CopyOnWriteArrayList<>();
    private volatile RuntimeException failure;

    @Override
    public String encode(CharSequence rawPassword) {
      run(rawPassword);
      return "hash";
    }

    @Override
    public boolean matches(CharSequence rawPassword, String encodedPassword) {
      run(rawPassword);
      return true;
    }

    private void run(CharSequence rawPassword) {
      order.add(rawPassword.toString());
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
