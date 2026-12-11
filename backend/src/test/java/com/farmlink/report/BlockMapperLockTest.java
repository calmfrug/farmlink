package com.farmlink.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.farmlink.report.domain.BlockLock;
import com.farmlink.report.mapper.BlockMapper;
import com.farmlink.support.BlockFixture;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.MemberFixture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class BlockMapperLockTest extends IntegrationTestBase {

  @Autowired BlockMapper mapper;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;
  @Autowired PlatformTransactionManager transactionManager;

  private final JdbcTemplate other =
      new JdbcTemplate(new DriverManagerDataSource(jdbcUrl(), dbUsername(), dbPassword()));

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM member_block");
    jdbc.update("DELETE FROM member WHERE email LIKE 'bml-%@farm.com'");
  }

  @Test
  @DisplayName("[RPT-07] findByIdForUpdate는 member_block 행을 FOR UPDATE로 잠가 다른 연결의 FOR SHARE를 막는다")
  void findByIdForUpdateLocksRowExclusively() {
    long aId = MemberFixture.insert(jdbc, encoder, "bml-a@farm.com", "USER", "ACTIVE");
    long bId = MemberFixture.insert(jdbc, encoder, "bml-b@farm.com", "USER", "ACTIVE");
    long adminId = MemberFixture.insert(jdbc, encoder, "bml-admin@farm.com", "ADMIN", "ACTIVE");
    long id = BlockFixture.active(jdbc, aId, bId, adminId);

    new TransactionTemplate(transactionManager)
        .executeWithoutResult(tx -> {
          BlockLock lock = mapper.findByIdForUpdate(id);

          assertThat(lock.active()).isTrue();
          assertThatThrownBy(() ->
                  other.queryForObject(
                      "SELECT id FROM member_block WHERE id = ? FOR SHARE NOWAIT", Long.class, id))
              .isInstanceOf(DataAccessException.class);
        });
  }
}
