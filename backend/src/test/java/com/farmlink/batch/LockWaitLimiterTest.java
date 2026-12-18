package com.farmlink.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.farmlink.batch.config.LockWaitLimiter;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class LockWaitLimiterTest extends SpyBeansIntegrationTestBase {

  @Autowired LockWaitLimiter lockWaitLimiter;
  @Autowired JdbcTemplate jdbc;
  @Autowired PlatformTransactionManager transactionManager;
  @Autowired javax.sql.DataSource dataSource;

  @AfterEach
  void tearDown() {
    jdbc.update("DELETE FROM member WHERE email LIKE 'lwl-%@farm.com'");
  }

  @Test
  @DisplayName("[BAT-01] LockWaitLimiter는 트랜잭션 안 작업에서 잠금 대기 제한을 3으로 바꾸고 성공한 뒤 같은 커넥션의 값을 원래대로 되돌린다")
  void setsLimitInsideWorkAndRestoresAfterSuccess() {
    int original = timeout();
    assertThat(original).isEqualTo(50);

    new TransactionTemplate(transactionManager)
        .executeWithoutResult(status -> {
          lockWaitLimiter.limit(() -> assertThat(timeout()).isEqualTo(3));
          assertThat(timeout()).isEqualTo(original);
        });

    assertThat(timeout()).isEqualTo(original);
  }

  @Test
  @DisplayName("[BAT-01] LockWaitLimiter 작업이 잠금 대기 초과로 실패하면 같은 예외가 그대로 나가고 같은 커넥션의 값은 원래대로다")
  void restoresAfterLockWaitTimeoutFailure() throws Exception {
    long memberId =
        MemberFixture.insert(jdbc, passwordEncoder, "lwl-member@farm.com", "USER", "ACTIVE");
    Connection holder = openLockHolder();
    try {
      lockMember(holder, memberId);
      new TransactionTemplate(transactionManager)
          .executeWithoutResult(status -> {
            int original = timeout();
            assertThat(original).isEqualTo(50);

            Throwable failure =
                catchThrowable(() ->
                    lockWaitLimiter.limit(() ->
                        jdbc.queryForObject(
                            "SELECT id FROM member WHERE id = ? FOR UPDATE",
                            Long.class,
                            memberId)));

            assertThat(failure).isInstanceOf(PessimisticLockingFailureException.class);
            assertThat(timeout()).isEqualTo(original);
            status.setRollbackOnly();
          });
    } finally {
      rollbackAndClose(holder);
    }
  }

  @Test
  @DisplayName("[BAT-01] LockWaitLimiter를 트랜잭션 밖에서 부르면 실패하고 작업을 실행하지 않는다")
  void rejectsOutsideTransaction() {
    AtomicBoolean ran = new AtomicBoolean(false);

    assertThatThrownBy(() -> lockWaitLimiter.limit(() -> ran.set(true)))
        .isInstanceOf(IllegalTransactionStateException.class);
    assertThat(ran).isFalse();
  }

  @Test
  @DisplayName(
      "[BAT-01] 작업 중 커넥션이 죽어 되돌리기가 실패하면 예외가 나가고, 그 뒤 Hikari 풀에서 동시에 빌린 커넥션 모두의 잠금 대기 제한이 50이다")
  void killedConnectionRestoreFailureDoesNotLeakLimitToPool() throws Exception {
    JdbcTemplate root =
        new JdbcTemplate(new DriverManagerDataSource(jdbcUrl(), "root", dbPassword()));

    Throwable failure =
        catchThrowable(() ->
            new TransactionTemplate(transactionManager)
                .executeWithoutResult(status ->
                    lockWaitLimiter.limit(() -> {
                      Long connectionId = jdbc.queryForObject("SELECT CONNECTION_ID()", Long.class);
                      root.execute("KILL " + connectionId);
                    })));

    assertThat(failure).isNotNull();
    HikariDataSource hikari = (HikariDataSource) dataSource;
    List<Connection> borrowed = new ArrayList<>();
    try {
      for (int i = 0; i < hikari.getMaximumPoolSize(); i++) {
        borrowed.add(hikari.getConnection());
      }
      assertThat(borrowed).hasSize(hikari.getMaximumPoolSize());
      for (Connection connection : borrowed) {
        assertThat(timeoutOf(connection)).isEqualTo(50);
      }
    } finally {
      for (Connection connection : borrowed) {
        try {
          connection.close();
        } catch (SQLException e) {
          throw new IllegalStateException(e);
        }
      }
    }
  }

  private int timeoutOf(Connection connection) throws SQLException {
    try (Statement statement = connection.createStatement();
        ResultSet result = statement.executeQuery("SELECT @@SESSION.innodb_lock_wait_timeout")) {
      assertThat(result.next()).isTrue();
      return result.getInt(1);
    }
  }

  private int timeout() {
    Integer value = jdbc.queryForObject("SELECT @@SESSION.innodb_lock_wait_timeout", Integer.class);
    assertThat(value).isNotNull();
    return value;
  }

  private Connection openLockHolder() throws SQLException {
    Connection connection = DriverManager.getConnection(jdbcUrl(), dbUsername(), dbPassword());
    connection.setAutoCommit(false);
    return connection;
  }

  private void lockMember(Connection connection, long memberId) throws SQLException {
    try (PreparedStatement statement =
        connection.prepareStatement("SELECT id FROM member WHERE id = ? FOR UPDATE")) {
      statement.setLong(1, memberId);
      try (ResultSet result = statement.executeQuery()) {
        assertThat(result.next()).isTrue();
      }
    }
  }

  private void rollbackAndClose(Connection connection) {
    try {
      connection.rollback();
    } catch (SQLException e) {
      throw new IllegalStateException(e);
    } finally {
      try {
        connection.close();
      } catch (SQLException e) {
        throw new IllegalStateException(e);
      }
    }
  }
}
