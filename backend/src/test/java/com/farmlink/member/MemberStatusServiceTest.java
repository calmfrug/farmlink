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
  @DisplayName("isActive는 ACTIVE만 true이고 SUSPENDED·WITHDRAWN·없는 id는 false다")
  void isActive() {
    long active = insert("a@farm.com", "ACTIVE");
    long suspended = insert("s@farm.com", "SUSPENDED");
    long withdrawn = insert("w@farm.com", "WITHDRAWN");

    assertThat(reader.isActive(active)).isTrue();
    assertThat(reader.isActive(suspended)).isFalse();
    assertThat(reader.isActive(withdrawn)).isFalse();
    assertThat(reader.isActive(Long.MAX_VALUE)).isFalse();
  }

  private long insert(String email, String status) {
    return MemberFixture.insert(jdbc, passwordEncoder, email, "USER", status);
  }
}
