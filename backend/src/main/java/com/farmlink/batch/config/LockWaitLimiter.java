package com.farmlink.batch.config;

import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import javax.sql.DataSource;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Component
public class LockWaitLimiter {

  private static final int LIMIT_SECONDS = 3;
  private static final String READ_TIMEOUT_SQL = "SELECT @@SESSION.innodb_lock_wait_timeout";

  private final DataSource dataSource;

  public LockWaitLimiter(DataSource dataSource) {
    this.dataSource = dataSource;
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void limit(Runnable work) {
    Connection connection = DataSourceUtils.getConnection(dataSource);
    try {
      limit(connection, work);
    } finally {
      DataSourceUtils.releaseConnection(connection, dataSource);
    }
  }

  private void limit(Connection connection, Runnable work) {
    int original;
    try {
      original = readTimeout(connection);
      setTimeout(connection, LIMIT_SECONDS);
    } catch (SQLException e) {
      discard(connection);
      throw new DataAccessResourceFailureException("잠금 대기 제한을 바꾸지 못했습니다.", e);
    }
    Throwable workFailure = null;
    try {
      work.run();
    } catch (RuntimeException | Error e) {
      workFailure = e;
      throw e;
    } finally {
      try {
        setTimeout(connection, original);
      } catch (SQLException e) {
        discard(connection);
        DataAccessResourceFailureException restoreFailure =
            new DataAccessResourceFailureException("잠금 대기 제한을 되돌리지 못했습니다.", e);
        if (workFailure != null) {
          workFailure.addSuppressed(restoreFailure);
        } else {
          throw restoreFailure;
        }
      }
    }
  }

  private int readTimeout(Connection connection) throws SQLException {
    try (Statement statement = connection.createStatement();
        ResultSet result = statement.executeQuery(READ_TIMEOUT_SQL)) {
      if (!result.next()) {
        throw new SQLException("innodb_lock_wait_timeout 값을 읽지 못했습니다.");
      }
      return result.getInt(1);
    }
  }

  private void setTimeout(Connection connection, int seconds) throws SQLException {
    try (Statement statement = connection.createStatement()) {
      statement.execute("SET SESSION innodb_lock_wait_timeout = " + seconds);
    }
  }

  private void discard(Connection connection) {
    if (dataSource instanceof HikariDataSource hikari) {
      try {
        hikari.evictConnection(connection);
      } catch (RuntimeException ignored) {
      }
    }
    try {
      connection.abort(Runnable::run);
    } catch (SQLException e) {
      try {
        connection.close();
      } catch (SQLException ignored) {
      }
    }
  }
}
