package com.farmlink.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class ApplicationMigrationTest extends IntegrationTestBase {

  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  @Test
  @DisplayName(
      "[APP-01] V5 적용 뒤 같은 공고·작업자의 진행 중 행을 직접 2개 넣으면 UNIQUE (active_key, job_post_id) 위반이다")
  void activeRowsAreUnique() {
    long poster = MemberFixture.insert(jdbc, encoder, "mig-poster@farm.com", "USER", "ACTIVE");
    long worker = MemberFixture.insert(jdbc, encoder, "mig-worker@farm.com", "USER", "ACTIVE");
    long job = JobFixture.insert(jdbc, poster, "OPEN");
    ApplicationFixture.insert(jdbc, job, worker, "APPLIED");

    assertThatThrownBy(() -> ApplicationFixture.insert(jdbc, job, worker, "ACCEPTED"))
        .isInstanceOf(DuplicateKeyException.class)
        .hasMessageContaining("uk_job_application_active");
  }

  @Test
  @DisplayName("[APP-01] 끝난 지원 행은 active_key가 NULL이라 같은 공고·작업자로 여러 건 남을 수 있다")
  void finishedRowsAreNotUnique() {
    long poster = MemberFixture.insert(jdbc, encoder, "mig-poster@farm.com", "USER", "ACTIVE");
    long worker = MemberFixture.insert(jdbc, encoder, "mig-worker@farm.com", "USER", "ACTIVE");
    long job = JobFixture.insert(jdbc, poster, "OPEN");
    ApplicationFixture.insert(jdbc, job, worker, "CANCELED");
    ApplicationFixture.insert(jdbc, job, worker, "CANCELED");
    ApplicationFixture.insert(jdbc, job, worker, "APPLIED");

    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM job_application WHERE job_post_id = ?", Integer.class, job))
        .isEqualTo(3);
  }
}
