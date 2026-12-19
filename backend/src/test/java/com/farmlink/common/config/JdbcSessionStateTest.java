package com.farmlink.common.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.farmlink.support.IntegrationTestBase;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementCallback;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

class JdbcSessionStateTest extends IntegrationTestBase {

  private static final String WRITE = "UPDATE member SET name = name WHERE id = ?";

  @Autowired JdbcTemplate jdbc;
  @Autowired PlatformTransactionManager transactionManager;

  @Test
  @DisplayName("[BAT-01] 트랜잭션에서 쓰기 문장을 실행해도 드라이버가 읽기 전용 여부를 묻는 SELECT를 서버에 보내지 않는다")
  void writesDoNotQueryReadOnlyState() {
    Long selects =
        new TransactionTemplate(transactionManager)
            .execute(status -> {
              long before = selectCount();
              executeLikeMyBatis();
              executeLikeMyBatis();
              return selectCount() - before;
            });

    assertThat(selects).isZero();
  }

  @Test
  @DisplayName("[BAT-01] 읽기 전용 트랜잭션의 쓰기는 거부되고 같은 커넥션의 다음 트랜잭션은 쓸 수 있다")
  void readOnlyTransactionStillRejectsWrites() {
    TransactionTemplate readOnly = new TransactionTemplate(transactionManager);
    readOnly.setReadOnly(true);

    assertThatThrownBy(() -> readOnly.execute(status -> jdbc.update(WRITE, 0L)))
        .isInstanceOf(DataAccessException.class)
        .hasMessageContaining("read-only");

    TransactionTemplate writable = new TransactionTemplate(transactionManager);
    Long readOnlyConnection = readOnly.execute(status -> connectionId());
    Long writableConnection =
        writable.execute(status -> {
          jdbc.update(WRITE, 0L);
          return connectionId();
        });
    assertThat(writableConnection).isEqualTo(readOnlyConnection);
  }

  @Test
  @DisplayName("[BAT-01] 격리 수준을 바꾼 트랜잭션은 서버에 적용되고 끝나면 READ COMMITTED로 돌아온다")
  void isolationReachesServerAndIsRestored() {
    TransactionTemplate serializable = new TransactionTemplate(transactionManager);
    serializable.setIsolationLevel(TransactionDefinition.ISOLATION_SERIALIZABLE);

    String changed = serializable.execute(status -> connectionId() + " " + isolation());
    String restored =
        new TransactionTemplate(transactionManager)
            .execute(status -> connectionId() + " " + isolation());

    String connection = changed.split(" ")[0];
    assertThat(changed).isEqualTo(connection + " SERIALIZABLE");
    assertThat(restored).isEqualTo(connection + " READ-COMMITTED");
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

  private Long connectionId() {
    return jdbc.queryForObject("SELECT CONNECTION_ID()", Long.class);
  }

  private String isolation() {
    return jdbc.queryForObject("SELECT @@SESSION.transaction_isolation", String.class);
  }

  private long selectCount() {
    return jdbc.queryForObject(
        "SHOW SESSION STATUS LIKE 'Com_select'", (row, number) -> row.getLong("Value"));
  }
}
