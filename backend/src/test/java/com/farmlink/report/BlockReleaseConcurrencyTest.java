package com.farmlink.report;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.common.dto.ReasonRequest;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.report.dto.BlockItem;
import com.farmlink.report.service.BlockService;
import com.farmlink.support.BlockFixture;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.MemberFixture;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

class BlockReleaseConcurrencyTest extends IntegrationTestBase {

  private static final String REASON_1 = "첫 번째 관리자가 해제합니다.";
  private static final String REASON_2 = "두 번째 관리자가 해제합니다.";

  @Autowired BlockService service;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long aId;
  private long bId;
  private long admin1Id;
  private long admin2Id;

  @BeforeEach
  void setUp() {
    aId = MemberFixture.insert(jdbc, encoder, "brc-a@farm.com", "USER", "ACTIVE");
    bId = MemberFixture.insert(jdbc, encoder, "brc-b@farm.com", "USER", "ACTIVE");
    admin1Id = MemberFixture.insert(jdbc, encoder, "brc-admin1@farm.com", "ADMIN", "ACTIVE");
    admin2Id = MemberFixture.insert(jdbc, encoder, "brc-admin2@farm.com", "ADMIN", "ACTIVE");
  }

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM member_block");
    jdbc.update("DELETE FROM member WHERE email LIKE 'brc-%@farm.com'");
  }

  @Test
  @DisplayName(
      "[RPT-07] 활성 차단 1건을 관리자 둘이 동시에 해제하면 1건 200, 1건 409 INVALID_STATE이고 해제 기록은 성공한 관리자의 것이다")
  void twoAdminsReleaseSameBlock() throws Exception {
    long id = BlockFixture.active(jdbc, aId, bId, admin1Id);

    List<Outcome> outcomes =
        runTogether(
            () -> service.release(id, new ReasonRequest(REASON_1), admin1Id),
            () -> service.release(id, new ReasonRequest(REASON_2), admin2Id));

    assertThat(outcomes.stream().filter(Outcome::succeeded).count()).isEqualTo(1);
    assertThat(outcomes.stream().filter(o -> o.error() == ErrorCode.INVALID_STATE).count())
        .isEqualTo(1);
    BlockItem winner =
        outcomes.stream().filter(Outcome::succeeded).findFirst().orElseThrow().item();
    Map<String, Object> row =
        jdbc.queryForMap("SELECT released_by, release_reason FROM member_block WHERE id = ?", id);
    assertThat(row.get("released_by")).isEqualTo(winner.releasedBy().id());
    assertThat(row.get("release_reason")).isEqualTo(winner.releaseReason());
  }

  private record Outcome(BlockItem item, ErrorCode error) {
    boolean succeeded() {
      return item != null;
    }
  }

  @SafeVarargs
  private List<Outcome> runTogether(Callable<BlockItem>... calls) throws Exception {
    CountDownLatch start = new CountDownLatch(1);
    List<Outcome> outcomes = new ArrayList<>();
    try (var executor = Executors.newFixedThreadPool(calls.length)) {
      List<Future<Outcome>> futures = new ArrayList<>();
      for (Callable<BlockItem> call : calls) {
        futures.add(
            executor.submit(() -> {
              start.await();
              try {
                return new Outcome(call.call(), null);
              } catch (BusinessException e) {
                return new Outcome(null, e.errorCode());
              }
            }));
      }
      start.countDown();
      for (Future<Outcome> future : futures) {
        outcomes.add(future.get());
      }
    }
    return outcomes;
  }
}
