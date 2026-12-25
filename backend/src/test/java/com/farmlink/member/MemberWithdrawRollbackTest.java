package com.farmlink.member;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.farmlink.member.domain.MemberWithdrawnEvent;
import com.farmlink.member.dto.WithdrawRequest;
import com.farmlink.member.service.MemberAccountService;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.context.annotation.Import;
import org.springframework.context.event.EventListener;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

@Import(MemberWithdrawRollbackTest.FailingListener.class)
class MemberWithdrawRollbackTest extends IntegrationTestBase {

  private static final String EMAIL = "withdraw-rollback@farm.com";
  private static final String POSTER_EMAIL = "withdraw-rollback-poster@farm.com";

  @Autowired MemberAccountService accountService;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;
  @Autowired FailingListener failingListener;

  private long memberId;

  @AfterEach
  void cleanUp() {
    jdbc.update(
        "DELETE FROM job_application_date WHERE application_id IN (SELECT id FROM"
            + " job_application WHERE applicant_id = ?)",
        memberId);
    jdbc.update("DELETE FROM job_application WHERE applicant_id = ?", memberId);
    jdbc.update(
        "DELETE FROM job_post_date WHERE job_post_id IN"
            + " (SELECT id FROM job_post WHERE poster_id IN (SELECT id FROM member WHERE email = ?))",
        POSTER_EMAIL);
    jdbc.update(
        "DELETE FROM job_post WHERE poster_id IN (SELECT id FROM member WHERE email = ?)",
        POSTER_EMAIL);
    jdbc.update("DELETE FROM member WHERE id = ? OR email = ?", memberId, POSTER_EMAIL);
  }

  @Test
  @DisplayName("[MEM-04] 탈퇴 이벤트 리스너가 예외를 던지면 회원 비식별과 지원 취소가 모두 롤백된다")
  void listenerFailureRollsBackAll() {
    memberId = MemberFixture.insert(jdbc, encoder, EMAIL, "USER", "ACTIVE");
    long posterId = MemberFixture.insert(jdbc, encoder, POSTER_EMAIL, "USER", "ACTIVE");
    long applicationId =
        ApplicationFixture.insert(
            jdbc, JobFixture.insert(jdbc, posterId, "OPEN"), memberId, "APPLIED");

    assertThatThrownBy(
            () -> accountService.withdraw(memberId, new WithdrawRequest(PASSWORD), "127.0.0.1"))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("listener failure");

    assertThat(failingListener.seenInsideTransaction)
        .containsEntry("member_status", "WITHDRAWN")
        .containsEntry("application_status", "CANCELED");
    assertThat(
            jdbc.queryForMap(
                "SELECT email, name, phone, status, withdrawn_at FROM member WHERE id = ?",
                memberId))
        .containsEntry("email", EMAIL)
        .containsEntry("name", "김농부")
        .containsEntry("phone", "010-1234-5678")
        .containsEntry("status", "ACTIVE")
        .containsEntry("withdrawn_at", null);
    assertThat(
            jdbc.queryForMap(
                "SELECT status, canceled_by FROM job_application WHERE id = ?", applicationId))
        .containsEntry("status", "APPLIED")
        .containsEntry("canceled_by", null);
  }

  @TestComponent
  static class FailingListener {

    private final JdbcTemplate jdbc;
    Map<String, Object> seenInsideTransaction = Map.of();

    FailingListener(JdbcTemplate jdbc) {
      this.jdbc = jdbc;
    }

    @EventListener
    @Order(Ordered.LOWEST_PRECEDENCE)
    public void onWithdrawn(MemberWithdrawnEvent event) {
      seenInsideTransaction =
          jdbc.queryForMap(
              "SELECT m.status AS member_status, a.status AS application_status FROM member m"
                  + " JOIN job_application a ON a.applicant_id = m.id WHERE m.id = ?",
              event.memberId());
      throw new IllegalStateException("listener failure");
    }
  }
}
