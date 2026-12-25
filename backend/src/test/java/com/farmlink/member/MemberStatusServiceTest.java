package com.farmlink.member;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.common.security.MemberStatusReader;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.MemberFixture;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class MemberStatusServiceTest extends IntegrationTestBase {

  @Autowired MemberStatusReader reader;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder passwordEncoder;

  @Test
  @DisplayName("isCurrent는 ACTIVE만 true이고 SUSPENDED·WITHDRAWN·없는 id는 false다")
  void isCurrentByStatus() {
    long active = insert("a@farm.com", "ACTIVE");
    long suspended = insert("s@farm.com", "SUSPENDED");
    long withdrawn = insert("w@farm.com", "WITHDRAWN");

    assertThat(reader.isCurrent(active, 0)).isTrue();
    assertThat(reader.isCurrent(suspended, 0)).isFalse();
    assertThat(reader.isCurrent(withdrawn, 0)).isFalse();
    assertThat(reader.isCurrent(Long.MAX_VALUE, 0)).isFalse();
  }

  @Test
  @DisplayName("[MEM-11] isCurrent는 credential_version이 다르면 ACTIVE여도 false다")
  void isCurrentByCredentialVersion() {
    long id = insert("a@farm.com", "ACTIVE");
    jdbc.update("UPDATE member SET credential_version = 3 WHERE id = ?", id);

    assertThat(reader.isCurrent(id, 3)).isTrue();
    assertThat(reader.isCurrent(id, 2)).isFalse();
  }

  private long insert(String email, String status) {
    return MemberFixture.insert(jdbc, passwordEncoder, email, "USER", status);
  }
}
