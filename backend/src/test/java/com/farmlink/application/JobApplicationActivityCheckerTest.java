package com.farmlink.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.job.service.ApplicationActivityChecker;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class JobApplicationActivityCheckerTest extends SpyBeansIntegrationTestBase {

  @Autowired ApplicationActivityChecker checker;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  @Test
  @DisplayName("[APP-01] 지원 이력이 있는 공고와 없는 공고 id를 함께 주면 이력 있는 id만 돌려준다")
  void returnsOnlyJobIdsWithApplication() {
    long posterId = MemberFixture.insert(jdbc, encoder, "poster@farm.com", "USER", "ACTIVE");
    long workerId = MemberFixture.insert(jdbc, encoder, "worker@farm.com", "USER", "ACTIVE");
    long with = job(posterId);
    long without = job(posterId);
    ApplicationFixture.insert(jdbc, with, workerId, "CANCELED");

    assertThat(checker.jobIdsWithAnyApplication(List.of(with, without))).containsExactly(with);
  }

  @Test
  @DisplayName("[APP-01] 빈 id 목록을 주면 빈 집합을 돌려준다")
  void emptyIdsGiveEmptySet() {
    assertThat(checker.jobIdsWithAnyApplication(List.of())).isEqualTo(Set.of());
  }

  private long job(long posterId) {
    return JobFixture.insert(
        jdbc,
        posterId,
        "OPEN",
        LocalDateTime.of(2031, 3, 1, 9, 0),
        List.of(LocalDate.of(2031, 4, 5)));
  }
}
