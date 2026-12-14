package com.farmlink.member;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.farmlink.common.dto.ReasonRequest;
import com.farmlink.member.domain.MemberSuspendedEvent;
import com.farmlink.member.service.MemberAdminService;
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

@Import(MemberSuspendRollbackTest.FailingListener.class)
class MemberSuspendRollbackTest extends IntegrationTestBase {

  private static final String ADMIN_EMAIL = "suspend-rollback-admin@farm.com";
  private static final String TARGET_EMAIL = "suspend-rollback-target@farm.com";
  private static final String OTHER_EMAIL = "suspend-rollback-other@farm.com";

  @Autowired MemberAdminService memberAdminService;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;
  @Autowired FailingListener failingListener;

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM job_application_date");
    jdbc.update("DELETE FROM job_application");
    jdbc.update("DELETE FROM job_post_date");
    jdbc.update("DELETE FROM job_post");
    jdbc.update(
        "DELETE FROM member_history WHERE member_id IN (SELECT id FROM member WHERE email LIKE"
            + " 'suspend-rollback-%@farm.com')");
    jdbc.update("DELETE FROM member WHERE email LIKE 'suspend-rollback-%@farm.com'");
  }

  @Test
  @DisplayName("[MEM-06] 정지 이벤트 리스너가 예외를 던지면 회원 상태와 지원 취소가 모두 롤백된다")
  void listenerFailureRollsBackAll() {
    long adminId = MemberFixture.insert(jdbc, encoder, ADMIN_EMAIL, "ADMIN", "ACTIVE");
    long targetId = MemberFixture.insert(jdbc, encoder, TARGET_EMAIL, "USER", "ACTIVE");
    long otherId = MemberFixture.insert(jdbc, encoder, OTHER_EMAIL, "USER", "ACTIVE");
    long applicationId =
        ApplicationFixture.insert(
            jdbc, JobFixture.insert(jdbc, otherId, "OPEN"), targetId, "APPLIED");

    assertThatThrownBy(() ->
            memberAdminService.suspend(targetId, new ReasonRequest("허위 정보로 가입한 사실이 확인됨"), adminId))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("listener failure");

    assertThat(failingListener.seenInsideTransaction)
        .containsEntry("member_status", "SUSPENDED")
        .containsEntry("application_status", "CANCELED");
    assertThat(
            jdbc.queryForObject("SELECT status FROM member WHERE id = ?", String.class, targetId))
        .isEqualTo("ACTIVE");
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM member_history WHERE member_id = ?", Integer.class, targetId))
        .isZero();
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
    public void onSuspended(MemberSuspendedEvent event) {
      seenInsideTransaction =
          jdbc.queryForMap(
              "SELECT m.status AS member_status, a.status AS application_status FROM member m"
                  + " JOIN job_application a ON a.applicant_id = m.id WHERE m.id = ?",
              event.memberId());
      throw new IllegalStateException("listener failure");
    }
  }
}
