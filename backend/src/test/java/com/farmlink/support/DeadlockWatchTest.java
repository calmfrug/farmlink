package com.farmlink.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DeadlockLoserDataAccessException;

class DeadlockWatchTest {

  @AfterEach
  void reset() {
    DeadlockWatch.clear();
  }

  @Test
  @DisplayName("409 CONFLICT_RETRY 응답이 섞이면 failIfAny가 실패한다")
  void conflictRetryResponseFails() {
    DeadlockWatch.recordResponse(409, "{\"code\":\"CONFLICT_RETRY\",\"message\":\"잠시 후\"}");

    assertThatThrownBy(DeadlockWatch::failIfAny)
        .isInstanceOf(AssertionError.class)
        .hasMessageContaining("CONFLICT_RETRY");
  }

  @Test
  @DisplayName("업무 409(INVALID_STATE)와 200 응답은 failIfAny를 통과한다")
  void businessConflictPasses() {
    DeadlockWatch.recordResponse(409, "{\"code\":\"INVALID_STATE\"}");
    DeadlockWatch.recordResponse(200, "{}");

    assertThatCode(DeadlockWatch::failIfAny).doesNotThrowAnyException();
  }

  @Test
  @DisplayName("교착 예외(DeadlockLoserDataAccessException)를 삼킨 outcome도 failIfAny가 실패한다")
  void deadlockExceptionFails() {
    String outcome =
        DeadlockWatch.outcome(
            () -> {
              throw new DeadlockLoserDataAccessException("deadlock", null);
            });

    assertThat(outcome).startsWith("DeadlockLoserDataAccessException");
    assertThatThrownBy(DeadlockWatch::failIfAny)
        .isInstanceOf(AssertionError.class)
        .hasMessageContaining("DeadlockLoserDataAccessException");
  }

  @Test
  @DisplayName("잠금 대기 초과(CannotAcquireLockException)를 삼킨 outcome도 failIfAny가 실패한다")
  void lockTimeoutExceptionFails() {
    DeadlockWatch.outcome(
        () -> {
          throw new CannotAcquireLockException("timeout");
        });

    assertThatThrownBy(DeadlockWatch::failIfAny).isInstanceOf(AssertionError.class);
  }

  @Test
  @DisplayName("업무 예외를 삼킨 outcome은 failIfAny를 통과한다")
  void businessExceptionPasses() {
    String outcome =
        DeadlockWatch.outcome(
            () -> {
              throw new BusinessException(ErrorCode.INVALID_STATE);
            });

    assertThat(outcome).startsWith("BusinessException");
    assertThatCode(DeadlockWatch::failIfAny).doesNotThrowAnyException();
  }

  @Test
  @DisplayName("failIfAny는 기록을 비워 다음 테스트로 새지 않는다")
  void failIfAnyClears() {
    DeadlockWatch.recordResponse(409, "{\"code\":\"CONFLICT_RETRY\"}");
    assertThatThrownBy(DeadlockWatch::failIfAny).isInstanceOf(AssertionError.class);

    assertThatCode(DeadlockWatch::failIfAny).doesNotThrowAnyException();
  }
}
