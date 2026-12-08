package com.farmlink.job;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.job.domain.JobStatus;
import com.farmlink.job.dto.JobView;
import com.farmlink.job.dto.Viewer;
import com.farmlink.job.service.JobService;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class JobRequireViewableTest extends IntegrationTestBase {

  private static final LocalDate FIRST = LocalDate.of(2031, 4, 1);
  private static final LocalDate LAST = LocalDate.of(2031, 4, 5);

  @Autowired JobService service;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long posterId;
  private long otherId;
  private long adminId;

  @BeforeEach
  void setUp() {
    posterId = MemberFixture.insert(jdbc, encoder, "poster@farm.com", "USER", "ACTIVE");
    otherId = MemberFixture.insert(jdbc, encoder, "other@farm.com", "USER", "ACTIVE");
    adminId = MemberFixture.insert(jdbc, encoder, "admin@farm.com", "ADMIN", "ACTIVE");
  }

  @Test
  @DisplayName("[JOB-03] OPEN 공고를 비로그인 Viewer로 requireViewable하면 JobView가 공고 값이다")
  void anonymousGetsJobView() {
    long id = insert("OPEN");

    JobView view = service.requireViewable(id, Viewer.anonymous());

    assertThat(view).isEqualTo(new JobView(id, posterId, JobStatus.OPEN, FIRST, LAST));
  }

  @Test
  @DisplayName("[JOB-03] PENDING 공고는 작성자와 관리자 Viewer는 JobView를 받고 다른 USER는 404 NOT_FOUND다")
  void pendingOnlyForPosterAndAdmin() {
    long id = insert("PENDING");

    assertThat(service.requireViewable(id, new Viewer(posterId, false)).id()).isEqualTo(id);
    assertThat(service.requireViewable(id, new Viewer(adminId, true)).id()).isEqualTo(id);
    assertThatThrownBy(() -> service.requireViewable(id, new Viewer(otherId, false)))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.NOT_FOUND));
  }

  @Test
  @DisplayName(
      "[JOB-03] (E-05) 작성자가 SUSPENDED인 OPEN 공고를 다른 USER Viewer로 requireViewable하면 404 NOT_FOUND다")
  void suspendedPosterHidden() {
    long id = insert("OPEN");
    jdbc.update("UPDATE member SET status = 'SUSPENDED' WHERE id = ?", posterId);

    assertThatThrownBy(() -> service.requireViewable(id, new Viewer(otherId, false)))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.NOT_FOUND));
  }

  private long insert(String status) {
    return JobFixture.insert(
        jdbc, posterId, status, LocalDateTime.of(2031, 3, 1, 9, 0), List.of(LAST, FIRST));
  }
}
