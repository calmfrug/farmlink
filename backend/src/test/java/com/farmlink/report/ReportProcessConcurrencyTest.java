package com.farmlink.report;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.report.domain.MemberBlockedEvent;
import com.farmlink.report.domain.ReportStatus;
import com.farmlink.report.dto.ProcessRequest;
import com.farmlink.report.dto.ReportAdminDetail;
import com.farmlink.report.service.ReportService;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.ReportFixture;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.context.PayloadApplicationEvent;
import org.springframework.context.event.ApplicationEventMulticaster;
import org.springframework.context.support.AbstractApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

class ReportProcessConcurrencyTest extends IntegrationTestBase {

  private static final String COMMENT = "노쇼 이력과 신고 내용이 일치해 승인합니다.";
  private static final LocalDateTime CREATED_AT = LocalDateTime.of(2031, 3, 10, 9, 0);

  @Autowired ReportService service;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;
  @Autowired ApplicationContext context;

  private final List<MemberBlockedEvent> blocked = new CopyOnWriteArrayList<>();
  private final ApplicationListener<ApplicationEvent> recorder =
      event -> {
        if (event instanceof PayloadApplicationEvent<?> payload
            && payload.getPayload() instanceof MemberBlockedEvent e) {
          blocked.add(e);
        }
      };

  private long aId;
  private long bId;
  private long admin1Id;
  private long admin2Id;

  @BeforeEach
  void setUp() {
    aId = MemberFixture.insert(jdbc, encoder, "rpp-a@farm.com", "USER", "ACTIVE");
    bId = MemberFixture.insert(jdbc, encoder, "rpp-b@farm.com", "USER", "ACTIVE");
    admin1Id = MemberFixture.insert(jdbc, encoder, "rpp-admin1@farm.com", "ADMIN", "ACTIVE");
    admin2Id = MemberFixture.insert(jdbc, encoder, "rpp-admin2@farm.com", "ADMIN", "ACTIVE");
    multicaster().addApplicationListener(recorder);
  }

  @AfterEach
  void cleanUp() {
    multicaster().removeApplicationListener(recorder);
    jdbc.update("UPDATE report SET block_id = NULL");
    jdbc.update("DELETE FROM member_block");
    jdbc.update("DELETE FROM report");
    jdbc.update("DELETE FROM member WHERE email LIKE 'rpp-%@farm.com'");
  }

  @Test
  @DisplayName("[RPT-04] RECEIVED 신고 1건을 관리자 둘이 동시에 승인하면 1건 200, 1건 409 INVALID_STATE이고 차단은 1행이다")
  void twoAdminsAcceptSameReport() throws Exception {
    long id = ReportFixture.insert(jdbc, aId, bId, CREATED_AT);

    List<Outcome> outcomes =
        runTogether(
            () -> service.accept(id, new ProcessRequest(COMMENT), admin1Id),
            () -> service.accept(id, new ProcessRequest(COMMENT), admin2Id));

    assertThat(outcomes.stream().filter(Outcome::succeeded).count()).isEqualTo(1);
    assertThat(outcomes.stream().filter(o -> o.error() == ErrorCode.INVALID_STATE).count())
        .isEqualTo(1);
    assertThat(blockCount()).isEqualTo(1);
    assertThat(jdbc.queryForObject("SELECT status FROM report WHERE id = ?", String.class, id))
        .isEqualTo("ACCEPTED");
    assertThat(blocked).hasSize(1);
  }

  @Test
  @DisplayName(
      "[RPT-05] A→B, B→A RECEIVED 신고 2건을 동시에 승인하면 둘 다 ACCEPTED, 활성 차단 1행, 두 block_id가 같고 이벤트는 1번이다")
  void acceptBothDirectionsTogether() throws Exception {
    long aToB = ReportFixture.insert(jdbc, aId, bId, CREATED_AT);
    long bToA = ReportFixture.insert(jdbc, bId, aId, CREATED_AT);

    List<Outcome> outcomes =
        runTogether(
            () -> service.accept(aToB, new ProcessRequest(COMMENT), admin1Id),
            () -> service.accept(bToA, new ProcessRequest(COMMENT), admin2Id));

    assertThat(outcomes).allMatch(Outcome::succeeded);
    assertThat(outcomes)
        .extracting(o -> o.detail().status())
        .containsExactly(ReportStatus.ACCEPTED, ReportStatus.ACCEPTED);
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM member_block WHERE released_at IS NULL", Integer.class))
        .isEqualTo(1);
    Long blockId =
        jdbc.queryForObject("SELECT id FROM member_block WHERE released_at IS NULL", Long.class);
    assertThat(blockIdOf(aToB)).isEqualTo(blockId);
    assertThat(blockIdOf(bToA)).isEqualTo(blockId);
    assertThat(blocked)
        .containsExactly(new MemberBlockedEvent(Math.min(aId, bId), Math.max(aId, bId)));
  }

  private record Outcome(ReportAdminDetail detail, ErrorCode error) {
    boolean succeeded() {
      return detail != null;
    }
  }

  @SafeVarargs
  private List<Outcome> runTogether(Callable<ReportAdminDetail>... calls) throws Exception {
    CountDownLatch start = new CountDownLatch(1);
    List<Outcome> outcomes = new ArrayList<>();
    try (var executor = Executors.newFixedThreadPool(calls.length)) {
      List<Future<Outcome>> futures = new ArrayList<>();
      for (Callable<ReportAdminDetail> call : calls) {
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

  private Long blockIdOf(long reportId) {
    return jdbc.queryForObject("SELECT block_id FROM report WHERE id = ?", Long.class, reportId);
  }

  private int blockCount() {
    return jdbc.queryForObject("SELECT COUNT(*) FROM member_block", Integer.class);
  }

  private ApplicationEventMulticaster multicaster() {
    return context.getBean(
        AbstractApplicationContext.APPLICATION_EVENT_MULTICASTER_BEAN_NAME,
        ApplicationEventMulticaster.class);
  }
}
