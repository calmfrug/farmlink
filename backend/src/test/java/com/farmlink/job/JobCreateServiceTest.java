package com.farmlink.job;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import com.farmlink.common.code.service.CommonCodeService;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.common.file.FileStorage;
import com.farmlink.job.dto.JobCreateRequest;
import com.farmlink.job.dto.JobDetail;
import com.farmlink.job.mapper.JobMapper;
import com.farmlink.job.service.ApplicationActivityChecker;
import com.farmlink.job.service.JobDetailConverter;
import com.farmlink.job.service.JobService;
import com.farmlink.member.service.MemberService;
import com.farmlink.notification.service.NotificationService;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.OfferCheckers;
import com.farmlink.support.ReportCheckers;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class JobCreateServiceTest extends IntegrationTestBase {

  private static final Instant NOW = Instant.parse("2026-12-08T03:00:00Z");
  private static final LocalDate TODAY = LocalDate.of(2026, 12, 8);

  @Autowired JobMapper mapper;
  @Autowired MemberService memberService;
  @Autowired CommonCodeService commonCodeService;
  @Autowired JobDetailConverter converter;
  @Autowired ObjectProvider<ApplicationActivityChecker> activityChecker;
  @Autowired FileStorage fileStorage;
  @Autowired ApplicationEventPublisher eventPublisher;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder passwordEncoder;

  private JobService service;
  private long posterId;

  @BeforeEach
  void setUp() {
    Clock fixed = Clock.fixed(NOW, ZoneId.of("Asia/Seoul"));
    service = serviceWith(fixed);
    posterId = MemberFixture.insert(jdbc, passwordEncoder, "poster@farm.com", "USER", "ACTIVE");
  }

  @Test
  @DisplayName("[JOB-01] (E-08) 오늘 + 61일 작업일은 400 INVALID_INPUT, field workDates다")
  void rejectsDayAfterWindow() {
    assertWorkDatesRejected(List.of(TODAY.plusDays(61)), "작업일 범위를 벗어났습니다. 등록 가능한 날짜를 다시 고르세요.");
  }

  @Test
  @DisplayName("[JOB-01] (E-08) 내일과 오늘 + 60일 작업일은 OPEN 공고가 만들어진다")
  void acceptsWindowBoundaries() {
    JobDetail created =
        service.create(posterId, request(List.of(TODAY.plusDays(60), TODAY.plusDays(1))), null);

    assertThat(created.status().name()).isEqualTo("OPEN");
    assertThat(created.firstWorkDate()).isEqualTo(TODAY.plusDays(1));
    assertThat(created.lastWorkDate()).isEqualTo(TODAY.plusDays(60));
    assertThat(created.workDates()).containsExactly(TODAY.plusDays(1), TODAY.plusDays(60));
  }

  @Test
  @DisplayName("[JOB-01] Clock 고정, 등록하면 createdAt과 job_post의 created_at, updated_at이 고정 시각이다")
  void recordsFixedTime() {
    JobDetail created = service.create(posterId, request(List.of(TODAY.plusDays(2))), null);

    assertThat(created.createdAt().toInstant()).isEqualTo(NOW);
    Map<String, Object> row =
        jdbc.queryForMap("SELECT created_at, updated_at FROM job_post WHERE id = ?", created.id());
    assertThat(row.get("created_at").toString()).startsWith("2026-12-08T12:00");
    assertThat(row.get("updated_at").toString()).startsWith("2026-12-08T12:00");
  }

  @Test
  @DisplayName("[JOB-01] (E-08) 검증 중 자정을 넘겨도 created_at 날짜는 첫 작업일보다 앞선다")
  void readsClockOnce() {
    Instant beforeMidnight = Instant.parse("2026-12-08T14:59:59Z");
    Instant afterMidnight = Instant.parse("2026-12-08T15:00:00Z");
    ZoneId zone = ZoneId.of("Asia/Seoul");
    Clock crossing =
        new Clock() {
          private int reads;

          @Override
          public ZoneId getZone() {
            return zone;
          }

          @Override
          public Clock withZone(ZoneId zone) {
            return this;
          }

          @Override
          public Instant instant() {
            return reads++ == 0 ? beforeMidnight : afterMidnight;
          }
        };
    JobService crossingService = serviceWith(crossing);

    JobDetail created = crossingService.create(posterId, request(List.of(TODAY.plusDays(1))), null);

    LocalDate createdDate =
        jdbc.queryForObject(
            "SELECT DATE(created_at) FROM job_post WHERE id = ?", LocalDate.class, created.id());
    assertThat(createdDate).isEqualTo(TODAY);
    assertThat(createdDate).isBefore(created.firstWorkDate());
  }

  @Test
  @DisplayName("[JOB-01] (E-08) 작업일 0개는 400 INVALID_INPUT, field workDates다")
  void rejectsNoWorkDates() {
    assertWorkDatesRejected(List.of(), "작업일을 1일 이상 고르세요.");
  }

  @Test
  @DisplayName("[JOB-01] (E-08) 작업일 15개는 400 INVALID_INPUT, field workDates다")
  void rejectsFifteenWorkDates() {
    assertWorkDatesRejected(days(15), "작업일은 최대 14일까지 고르세요.");
  }

  @Test
  @DisplayName("[JOB-01] (E-08) 작업일 14개는 OPEN 공고가 만들어진다")
  void acceptsFourteenWorkDates() {
    JobDetail created = service.create(posterId, request(days(14)), null);

    assertThat(created.status().name()).isEqualTo("OPEN");
    assertThat(created.workDayCount()).isEqualTo(14);
  }

  @Test
  @DisplayName("[JOB-01] (E-08) 같은 날짜가 두 번 든 작업일은 400 INVALID_INPUT, field workDates다")
  void rejectsDuplicateWorkDates() {
    assertWorkDatesRejected(
        List.of(TODAY.plusDays(2), TODAY.plusDays(2)), "같은 날짜가 두 번 들어 있습니다. 중복을 지우세요.");
  }

  @Test
  @DisplayName("[JOB-01] 잠근 뒤 읽은 구인자 상태가 ACTIVE가 아니면 409 INVALID_STATE이고 job_post 행이 없다")
  void rejectsInactivePoster() {
    jdbc.update("UPDATE member SET status = 'SUSPENDED' WHERE id = ?", posterId);

    assertThatThrownBy(() -> service.create(posterId, request(List.of(TODAY.plusDays(2))), null))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.INVALID_STATE));
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM job_post", Integer.class)).isZero();
  }

  private void assertWorkDatesRejected(List<LocalDate> dates, String message) {
    assertThatThrownBy(() -> service.create(posterId, request(dates), null))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> {
              assertThat(e.errorCode()).isEqualTo(ErrorCode.INVALID_INPUT);
              assertThat(e.fieldErrors()).hasSize(1);
              assertThat(e.fieldErrors().get(0).field()).isEqualTo("workDates");
              assertThat(e.fieldErrors().get(0).message()).isEqualTo(message);
            });
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM job_post", Integer.class)).isZero();
  }

  private static List<LocalDate> days(int count) {
    return IntStream.rangeClosed(1, count).mapToObj(TODAY::plusDays).toList();
  }

  private static JobCreateRequest request(List<LocalDate> workDates) {
    return new JobCreateRequest(
        "사과 수확 일손 구합니다",
        "47",
        "FRUIT",
        "HARVEST",
        "경북 안동시",
        new BigDecimal("36.567890"),
        new BigDecimal("128.725678"),
        LocalTime.of(8, 0),
        LocalTime.of(17, 0),
        null,
        3,
        120000,
        null,
        null,
        null,
        workDates);
  }

  private JobService serviceWith(Clock clock) {
    return new JobService(
        mapper,
        null,
        memberService,
        commonCodeService,
        converter,
        activityChecker,
        OfferCheckers.none(),
        ReportCheckers.none(),
        fileStorage,
        eventPublisher,
        mock(NotificationService.class),
        clock);
  }
}
