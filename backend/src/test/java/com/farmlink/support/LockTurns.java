package com.farmlink.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.mockito.Mockito;
import org.mockito.invocation.InvocationOnMock;
import org.mockito.stubbing.Answer;

public final class LockTurns implements Answer<Object> {

  private static final long WAIT_SECONDS = 10;

  private final AtomicInteger arrivals = new AtomicInteger();
  private final CountDownLatch firstLocked = new CountDownLatch(1);
  private final CountDownLatch secondArrived = new CountDownLatch(1);

  @Override
  public Object answer(InvocationOnMock invocation) throws Throwable {
    if (arrivals.incrementAndGet() > 1) {
      secondArrived.countDown();
      return callReal(invocation);
    }
    Object locked = callReal(invocation);
    firstLocked.countDown();
    secondArrived.await(WAIT_SECONDS, TimeUnit.SECONDS);
    return locked;
  }

  public Answer<Object> holding() {
    return invocation -> {
      firstLocked.countDown();
      secondArrived.await(WAIT_SECONDS, TimeUnit.SECONDS);
      return callReal(invocation);
    };
  }

  public Answer<Object> arriving() {
    return invocation -> {
      Object result = callReal(invocation);
      secondArrived.countDown();
      return result;
    };
  }

  public List<String> run(Callable<String> first, Callable<String> second) throws Exception {
    try (var executor = Executors.newFixedThreadPool(2)) {
      Future<String> firstResult = executor.submit(first);
      boolean locked = firstLocked.await(WAIT_SECONDS, TimeUnit.SECONDS);
      Future<String> secondResult = executor.submit(second);
      List<String> results = List.of(firstResult.get(), secondResult.get());
      assertThat(locked).as("먼저 보낸 요청이 행을 잠갔다").isTrue();
      assertThat(secondArrived.getCount()).as("늦은 요청이 먼저 보낸 요청이 끝나기 전에 잠금까지 왔다").isZero();
      return results;
    }
  }

  private static Object callReal(InvocationOnMock invocation) throws Throwable {
    return Mockito.mockingDetails(invocation.getMock())
        .getMockCreationSettings()
        .getDefaultAnswer()
        .answer(invocation);
  }
}
