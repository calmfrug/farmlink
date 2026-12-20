package com.farmlink.common.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.farmlink.support.IntegrationTestBase;
import java.sql.Connection;
import java.sql.SQLException;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementCallback;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

class JdbcSessionStateTest extends IntegrationTestBase {

  private static final String WRITE = "UPDATE member SET name = name WHERE id = ?";

  @Autowired DataSource dataSource;

  private Connection connection;
  private JdbcTemplate jdbc;
  private TransactionTemplate writable;

  @BeforeEach
  void borrowOneConnection() throws SQLException {
    connection = dataSource.getConnection();
    jdbc = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
    writable = newTransaction();
  }

  @AfterEach
  void returnConnection() throws SQLException {
    connection.close();
  }

  @Test
  @DisplayName("[BAT-01] 풀에서 빌린 커넥션의 세션 잠금 대기 제한은 3초다")
  void poolConnectionHasLockWaitTimeoutThree() {
    Integer timeout =
        jdbc.queryForObject("SELECT @@SESSION.innodb_lock_wait_timeout", Integer.class);

    assertThat(timeout).isEqualTo(3);
  }

  @Test
  @DisplayName("[BAT-01] 트랜잭션에서 쓰기 문장을 실행해도 드라이버가 읽기 전용 여부를 묻는 SELECT를 서버에 보내지 않는다")
  void writesDoNotQueryReadOnlyState() {
    Long selects =
        writable.execute(status -> {
          long before = selectCount();
          executeLikeMyBatis();
          executeLikeMyBatis();
          return selectCount() - before;
        });

    assertThat(selects).isZero();
  }

  @Test
  @DisplayName("[BAT-01] 읽기 전용 트랜잭션은 서버 세션도 읽기 전용이라 쓰기가 거부되고 같은 커넥션의 다음 트랜잭션은 서버 세션도 쓰기 가능이다")
  void readOnlyReachesServerAndIsRestored() {
    TransactionTemplate readOnly = newTransaction();
    readOnly.setReadOnly(true);

    Integer duringReadOnly = readOnly.execute(status -> serverReadOnly());
    assertThat(duringReadOnly).isEqualTo(1);
    assertThatThrownBy(() -> readOnly.execute(status -> jdbc.update(WRITE, 0L)))
        .isInstanceOf(DataAccessException.class)
        .hasMessageContaining("read-only");

    Integer afterReadOnly =
        writable.execute(status -> {
          jdbc.update(WRITE, 0L);
          return serverReadOnly();
        });
    assertThat(afterReadOnly).isZero();
  }

  @Test
  @DisplayName("[BAT-01] 격리 수준을 바꾼 트랜잭션은 서버에 적용되고 끝나면 같은 커넥션이 READ COMMITTED로 돌아온다")
  void isolationReachesServerAndIsRestored() {
    TransactionTemplate serializable = newTransaction();
    serializable.setIsolationLevel(TransactionDefinition.ISOLATION_SERIALIZABLE);

    String changed = serializable.execute(status -> isolation());
    String restored = writable.execute(status -> isolation());

    assertThat(changed).isEqualTo("SERIALIZABLE");
    assertThat(restored).isEqualTo("READ-COMMITTED");
  }

  private TransactionTemplate newTransaction() {
    return new TransactionTemplate(new JdbcTransactionManager(jdbc.getDataSource()));
  }

  private void executeLikeMyBatis() {
    jdbc.execute(
        WRITE,
        (PreparedStatementCallback<Boolean>)
            statement -> {
              statement.setLong(1, 0L);
              return statement.execute();
            });
  }

  private int serverReadOnly() {
    return jdbc.queryForObject("SELECT @@SESSION.transaction_read_only", Integer.class);
  }

  private String isolation() {
    return jdbc.queryForObject("SELECT @@SESSION.transaction_isolation", String.class);
  }

  private long selectCount() {
    return jdbc.queryForObject(
        "SHOW SESSION STATUS LIKE 'Com_select'", (row, number) -> row.getLong("Value"));
  }
}
