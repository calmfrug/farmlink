package com.farmlink.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.farmlink.batch.config.LockWaitLimiter;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataAccessResourceFailureException;

class LockWaitLimiterRestoreTest {

  private final HikariDataSource dataSource = mock(HikariDataSource.class);
  private final Connection connection = mock(Connection.class);
  private final LockWaitLimiter limiter = new LockWaitLimiter(dataSource);

  @BeforeEach
  void setUp() throws SQLException {
    Statement statement = mock(Statement.class);
    ResultSet result = mock(ResultSet.class);
    when(dataSource.getConnection()).thenReturn(connection);
    when(connection.createStatement()).thenReturn(statement);
    when(statement.executeQuery(anyString())).thenReturn(result);
    when(result.next()).thenReturn(true);
    when(result.getInt(1)).thenReturn(50);
    when(statement.execute("SET SESSION innodb_lock_wait_timeout = 50"))
        .thenThrow(new SQLException("되돌리기 실패"));
  }

  @Test
  @DisplayName("[BAT-01] 작업이 성공해도 잠금 대기 제한을 되돌리지 못하면 커넥션을 풀에서 빼고 예외를 던진다")
  void restoreFailureEvictsConnection() throws SQLException {
    assertThatThrownBy(() -> limiter.limit(() -> {}))
        .isInstanceOf(DataAccessResourceFailureException.class);

    verify(dataSource).evictConnection(connection);
    verify(connection).abort(any());
  }

  @Test
  @DisplayName("[BAT-01] 작업이 실패하고 되돌리기도 실패하면 작업 예외를 그대로 던지고 되돌리기 예외를 붙이며 커넥션을 풀에서 뺀다")
  void workFailureIsKeptWhenRestoreFails() {
    CannotAcquireLockException workFailure = new CannotAcquireLockException("잠금 대기 초과");

    Throwable thrown =
        catchThrowable(() ->
            limiter.limit(() -> {
              throw workFailure;
            }));

    assertThat(thrown).isSameAs(workFailure);
    assertThat(thrown.getSuppressed())
        .singleElement()
        .isInstanceOf(DataAccessResourceFailureException.class);
    verify(dataSource).evictConnection(connection);
  }
}
