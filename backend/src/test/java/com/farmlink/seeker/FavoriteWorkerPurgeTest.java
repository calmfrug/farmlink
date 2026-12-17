package com.farmlink.seeker;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.seeker.service.FavoriteWorkerService;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.MemberFixture;
import java.time.LocalDateTime;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class FavoriteWorkerPurgeTest extends IntegrationTestBase {

  private static final LocalDateTime CREATED_AT = LocalDateTime.of(2031, 3, 1, 9, 0);

  @Autowired FavoriteWorkerService favoriteWorkerService;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  @Test
  @DisplayName("[PRV-04] deleteOf는 탈퇴 회원이 구인자이거나 작업자인 favorite_worker 행을 지우고 무관한 행은 그대로 둔다")
  void deleteOfDeletesRowsWhereMemberIsPosterOrWorker() {
    long target = member("fwpurge-target@farm.com", "USER", "WITHDRAWN");
    long otherA = member("fwpurge-a@farm.com", "USER", "ACTIVE");
    long otherB = member("fwpurge-b@farm.com", "USER", "ACTIVE");
    long posterRow = favorite(target, otherA);
    long workerRow = favorite(otherA, target);
    long unrelated = favorite(otherA, otherB);

    favoriteWorkerService.deleteOf(target);

    assertThat(favoriteIds()).containsExactly(unrelated);
    assertThat(favoriteIds()).doesNotContain(posterRow, workerRow);
  }

  private long member(String email, String type, String status) {
    return MemberFixture.insert(jdbc, encoder, email, type, status);
  }

  private long favorite(long posterId, long workerId) {
    jdbc.update(
        "INSERT INTO favorite_worker (poster_id, worker_id, created_at) VALUES (?, ?, ?)",
        posterId,
        workerId,
        CREATED_AT);
    return jdbc.queryForObject(
        "SELECT id FROM favorite_worker WHERE poster_id = ? AND worker_id = ?",
        Long.class,
        posterId,
        workerId);
  }

  private java.util.List<Long> favoriteIds() {
    return jdbc.queryForList(
        "SELECT id FROM favorite_worker WHERE poster_id IN"
            + " (SELECT id FROM member WHERE email LIKE 'fwpurge-%@farm.com')"
            + " OR worker_id IN (SELECT id FROM member WHERE email LIKE 'fwpurge-%@farm.com')"
            + " ORDER BY id",
        Long.class);
  }
}
