package com.farmlink.member;

import static org.assertj.core.api.Assertions.assertThat;

import com.farmlink.admin.service.AdminAccessLogService;
import com.farmlink.common.code.service.CommonCodeService;
import com.farmlink.member.dto.MemberActivity;
import com.farmlink.member.mapper.MemberHistoryMapper;
import com.farmlink.member.mapper.MemberMapper;
import com.farmlink.member.service.MemberAdminService;
import com.farmlink.member.service.MemberService;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.PasswordAttempts;
import com.farmlink.support.StatsFixture;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Transactional
class MemberAdminActivityServiceTest extends IntegrationTestBase {

  private static final Clock FIXED =
      Clock.fixed(Instant.parse("2031-04-01T03:00:00Z"), ZoneId.of("Asia/Seoul"));
  private static final LocalDate TODAY = LocalDate.of(2031, 4, 1);

  @Autowired MemberMapper mapper;
  @Autowired MemberHistoryMapper historyMapper;
  @Autowired MemberService memberService;
  @Autowired CommonCodeService commonCodeService;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private MemberAdminService service;
  private long target;
  private long other;

  @BeforeEach
  void setUp() {
    service =
        new MemberAdminService(
            mapper,
            historyMapper,
            memberService,
            commonCodeService,
            JsonMapper.builder().build(),
            FIXED,
            Mockito.mock(ApplicationEventPublisher.class),
            Mockito.mock(AdminAccessLogService.class),
            PasswordAttempts.limiter());
    target = MemberFixture.insert(jdbc, encoder, "target@farm.com", "USER", "ACTIVE");
    other = MemberFixture.insert(jdbc, encoder, "other@farm.com", "USER", "ACTIVE");
  }

  @Test
  @DisplayName("[GRD-07] 관리자 회원 상세 activity의 최근 90일 노쇼는 고정 시계 오늘 기준 D-89까지만 센다")
  void noShowWindowFollowsClock() {
    StatsFixture.noShowOn(jdbc, other, target, TODAY.minusDays(89));
    StatsFixture.noShowOn(jdbc, other, target, TODAY.minusDays(90));

    assertThat(service.get(target, 1L).activity().noShowDays90d()).isEqualTo(1);
  }

  @Test
  @DisplayName("[GRD-07] 관리자 회원 상세 activity는 내일 00:00에 끝난 완료와 내일 쓴 평가를 세지 않는다")
  void completionAndReviewCutoffFollowsClock() {
    LocalDateTime tomorrow = LocalDateTime.of(2031, 4, 2, 0, 0, 0);
    long job = StatsFixture.completedJob(jdbc, other, tomorrow.minusSeconds(1));
    StatsFixture.completedApplication(jdbc, job, target, tomorrow);
    StatsFixture.reviewOfWorker(jdbc, other, target, 5, tomorrow);
    StatsFixture.reviewOfWorker(jdbc, other, target, 3, tomorrow.minusSeconds(1));

    MemberActivity activity = service.get(target, 1L).activity();

    assertThat(activity.completedAsWorker()).isZero();
    assertThat(activity.reviewCount()).isEqualTo(1);
    assertThat(activity.avgRating()).isEqualTo(3.0);
  }
}
