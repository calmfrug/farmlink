package com.farmlink.member;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import com.farmlink.common.code.service.CommonCodeService;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.member.dto.MemberProfile;
import com.farmlink.member.mapper.MemberHistoryMapper;
import com.farmlink.member.mapper.MemberMapper;
import com.farmlink.member.service.MemberService;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.JobFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.StatsFixture;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class MemberProfileServiceTest extends IntegrationTestBase {

  private static final Clock FIXED =
      Clock.fixed(Instant.parse("2031-04-01T03:00:00Z"), ZoneId.of("Asia/Seoul"));
  private static final LocalDate TODAY = LocalDate.of(2031, 4, 1);
  private static final LocalDateTime BEFORE_TOMORROW = LocalDateTime.of(2031, 4, 1, 23, 59, 59);
  private static final LocalDateTime TOMORROW_START = LocalDateTime.of(2031, 4, 2, 0, 0, 0);

  @Autowired MemberMapper mapper;
  @Autowired CommonCodeService commonCodeService;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private MemberService service;
  private long target;
  private long other;

  @BeforeEach
  void setUp() {
    service =
        new MemberService(
            mapper,
            mock(MemberHistoryMapper.class),
            commonCodeService,
            FIXED,
            List.of(),
            event -> {},
            new AdminOtpProperties(false));
    target = MemberFixture.insert(jdbc, encoder, "target@farm.com", "USER", "ACTIVE");
    other = MemberFixture.insert(jdbc, encoder, "other@farm.com", "USER", "ACTIVE");
  }

  @Test
  @DisplayName("[GRD-07] 받은 평가 4, 5, 5(작업자 2건, 구인자 1건)면 avgRating 4.7, reviewCount 3이다")
  void averageOfWorkerAndPosterReviews() {
    StatsFixture.reviewOfWorker(jdbc, other, target, 4, BEFORE_TOMORROW);
    StatsFixture.reviewOfWorker(jdbc, other, target, 5, BEFORE_TOMORROW);
    StatsFixture.reviewOfPoster(jdbc, target, other, 5, BEFORE_TOMORROW);

    MemberProfile profile = service.getProfile(target);

    assertThat(profile.avgRating()).isEqualTo(4.7);
    assertThat(profile.reviewCount()).isEqualTo(3);
  }

  @Test
  @DisplayName("[GRD-07] 평균 4.25가 되는 평가는 avgRating 4.3으로 HALF_UP 한다")
  void roundsHalfUp() {
    StatsFixture.reviewOfWorker(jdbc, other, target, 4, BEFORE_TOMORROW);
    StatsFixture.reviewOfWorker(jdbc, other, target, 4, BEFORE_TOMORROW);
    StatsFixture.reviewOfWorker(jdbc, other, target, 4, BEFORE_TOMORROW);
    StatsFixture.reviewOfWorker(jdbc, other, target, 5, BEFORE_TOMORROW);

    assertThat(service.getProfile(target).avgRating()).isEqualTo(4.3);
  }

  @Test
  @DisplayName("[GRD-07] 내일 00:00에 쓴 평가는 오늘 기준 avgRating과 reviewCount에 들지 않는다")
  void excludesReviewCreatedFromTomorrow() {
    StatsFixture.reviewOfWorker(jdbc, other, target, 2, BEFORE_TOMORROW);
    StatsFixture.reviewOfWorker(jdbc, other, target, 5, TOMORROW_START);

    MemberProfile profile = service.getProfile(target);

    assertThat(profile.avgRating()).isEqualTo(2.0);
    assertThat(profile.reviewCount()).isEqualTo(1);
  }

  @Test
  @DisplayName("[GRD-07] NO_SHOW 근무 D-89와 D-90이 있으면 noShowCount90d는 1이다")
  void noShowWindowBoundary() {
    StatsFixture.noShowOn(jdbc, other, target, TODAY.minusDays(89));
    StatsFixture.noShowOn(jdbc, other, target, TODAY.minusDays(90));

    assertThat(service.getProfile(target).noShowCount90d()).isEqualTo(1);
  }

  @Test
  @DisplayName("[GRD-07] 오늘 NO_SHOW 근무는 noShowCount90d에 들고 내일 근무는 들지 않는다")
  void noShowWindowUpperBoundary() {
    StatsFixture.noShowOn(jdbc, other, target, TODAY);
    StatsFixture.noShowOn(jdbc, other, target, TODAY.plusDays(1));

    assertThat(service.getProfile(target).noShowCount90d()).isEqualTo(1);
  }

  @Test
  @DisplayName("[GRD-07] ATTENDED(SYSTEM) 근무는 noShowCount90d에 들지 않는다")
  void autoAttendedIsNotNoShow() {
    StatsFixture.autoAttendedOn(jdbc, other, target, TODAY.minusDays(1));

    assertThat(service.getProfile(target).noShowCount90d()).isZero();
  }

  @Test
  @DisplayName(
      "[GRD-07] 작업자로 COMPLETED 지원 1건, 구인자로 COMPLETED 공고 2건(1건만 COMPLETED 지원 있음)이면 completedCount는 2다")
  void completedCountIsWorkerPlusPosterWithCompletedApplication() {
    long workedJob = StatsFixture.completedJob(jdbc, other, BEFORE_TOMORROW);
    StatsFixture.completedApplication(jdbc, workedJob, target, BEFORE_TOMORROW);
    long withApplication = StatsFixture.completedJob(jdbc, target, BEFORE_TOMORROW);
    StatsFixture.completedApplication(jdbc, withApplication, other, BEFORE_TOMORROW);
    StatsFixture.completedJob(jdbc, target, BEFORE_TOMORROW);

    assertThat(service.getProfile(target).completedCount()).isEqualTo(2);
  }

  @Test
  @DisplayName("[GRD-07] finished_at이 내일 00:00인 COMPLETED 지원은 오늘 기준 completedCount에 들지 않는다")
  void applicationFinishedTomorrowIsNotCounted() {
    long job = StatsFixture.completedJob(jdbc, other, BEFORE_TOMORROW);
    StatsFixture.completedApplication(jdbc, job, target, TOMORROW_START);

    assertThat(service.getProfile(target).completedCount()).isZero();
  }

  @Test
  @DisplayName("[GRD-07] completed_at이 내일 00:00인 구인자 공고는 오늘 기준 completedCount에 들지 않는다")
  void jobCompletedTomorrowIsNotCounted() {
    long job = StatsFixture.completedJob(jdbc, target, TOMORROW_START);
    StatsFixture.completedApplication(jdbc, job, other, BEFORE_TOMORROW);

    assertThat(service.getProfile(target).completedCount()).isZero();
  }

  @Test
  @DisplayName("[GRD-07] NO_SHOW로 끝난 지원은 completedCount에 들지 않는다")
  void noShowApplicationIsNotCompleted() {
    long job = JobFixture.insert(jdbc, other, "CLOSED");
    StatsFixture.noShowApplication(jdbc, job, target, BEFORE_TOMORROW);

    assertThat(service.getProfile(target).completedCount()).isZero();
  }

  @Test
  @DisplayName("[GRD-07] 다른 회원의 평가·완료·노쇼는 대상 프로필에 섞이지 않는다")
  void doesNotMixOtherMembers() {
    StatsFixture.reviewOfWorker(jdbc, target, other, 1, BEFORE_TOMORROW);
    StatsFixture.noShowOn(jdbc, target, other, TODAY.minusDays(1));
    long job = StatsFixture.completedJob(jdbc, target, BEFORE_TOMORROW);
    StatsFixture.completedApplication(jdbc, job, other, BEFORE_TOMORROW);

    MemberProfile profile = service.getProfile(target);

    assertThat(profile.avgRating()).isNull();
    assertThat(profile.reviewCount()).isZero();
    assertThat(profile.noShowCount90d()).isZero();
    assertThat(profile.completedCount()).isEqualTo(1);
  }

  @Test
  @DisplayName("[GRD-07] getProfile은 ADMIN 회원과 없는 회원에 404 NOT_FOUND다")
  void adminAndMissingAreNotFound() {
    long admin = MemberFixture.insert(jdbc, encoder, "admin@farm.com", "ADMIN", "ACTIVE");

    assertThatThrownBy(() -> service.getProfile(admin))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.NOT_FOUND));
    assertThatThrownBy(() -> service.getProfile(Long.MAX_VALUE))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.NOT_FOUND));
  }
}
