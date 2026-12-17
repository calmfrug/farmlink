package com.farmlink.batch;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.batch.dto.BatchExecutionItem;
import com.farmlink.batch.service.DailyBatchLauncher;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.BatchFixture;
import com.farmlink.support.BlockFixture;
import com.farmlink.support.ImageBytes;
import com.farmlink.support.JobFixture;
import com.farmlink.support.JobOfferFixture;
import com.farmlink.support.JobQuestionFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.ReportFixture;
import com.farmlink.support.ReviewFixture;
import com.farmlink.support.SeekerPostFixture;
import com.farmlink.support.SettlementFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import com.farmlink.support.WorkScheduleFixture;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mockito;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.test.web.servlet.MockMvc;

@ExtendWith(OutputCaptureExtension.class)
class PurgeWithdrawnBatchTest extends SpyBeansIntegrationTestBase {

  private static final Clock FIXED =
      Clock.fixed(Instant.parse("2031-04-01T03:00:00Z"), ZoneId.of("Asia/Seoul"));
  private static final Clock NEXT_DAY =
      Clock.fixed(Instant.parse("2031-04-02T03:00:00Z"), ZoneId.of("Asia/Seoul"));
  private static final LocalDate TARGET = LocalDate.of(2031, 3, 31);
  private static final LocalDateTime WITHDRAWN_AT = LocalDateTime.of(2031, 3, 1, 14, 30);
  private static final LocalDateTime NOT_DUE_WITHDRAWN_AT = LocalDateTime.of(2031, 3, 2, 14, 30);
  private static final LocalDateTime CREATED_AT = LocalDateTime.of(2031, 3, 1, 9, 0);
  private static final LocalDate WORK_DATE = LocalDate.of(2031, 4, 20);
  private static final LocalDateTime NOW = LocalDateTime.of(2031, 3, 1, 12, 0);

  @Autowired DailyBatchLauncher launcher;
  @Autowired JobRepository jobRepository;
  @Autowired ThreadPoolTaskExecutor batchTaskExecutor;
  @Autowired JdbcTemplate jdbc;
  @Autowired MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    BatchFixture.deleteExecutionsAndStats(jdbc);
    emptyUploadDir();
    doReturn(FIXED.instant()).when(clock).instant();
  }

  @AfterEach
  void tearDown() {
    Mockito.reset(jobMapper, memberMapper);
    BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);
    BatchFixture.deleteExecutionsAndStats(jdbc);
    deleteTestRows();
    emptyUploadDir();
  }

  @Test
  @DisplayName(
      "[PRV-04] Given withdrawn_at 날짜 + 30일이 targetDate인 탈퇴 회원의 푸시 구독 2건과 알림 3건, When PURGE_WITHDRAWN 실행, Then 두 테이블 행이 모두 없고 purged_at이 채워진다")
  void purgesPushSubscriptionsAndNotificationsAtThirtyDays() {
    long target = withdrawn("pwb-t1@farm.com");
    for (int i = 0; i < 2; i++) {
      subscription(target, i);
    }
    for (int i = 0; i < 3; i++) {
      notification(target);
    }

    JobExecution execution = runAndWait();

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(count("push_subscription", target)).isZero();
    assertThat(count("notification", target)).isZero();
    assertThat(purgedAt(target)).isNotNull();
  }

  @Test
  @DisplayName(
      "[PRV-04] Given withdrawn_at 날짜 + 29일이 targetDate인 탈퇴 회원, When 실행, Then 푸시 구독·알림·공고·purged_at 어느 것도 바뀌지 않는다")
  void doesNotPurgeOneDayEarly() {
    long target = createMember("pwb-t2@farm.com", "WITHDRAWN", NOT_DUE_WITHDRAWN_AT, null);
    for (int i = 0; i < 2; i++) {
      subscription(target, i);
    }
    for (int i = 0; i < 3; i++) {
      notification(target);
    }
    long jobId = job(target, "OPEN");
    jdbc.update(
        "UPDATE job_post SET description = '상세 설명', work_detail = 'HARVEST', latitude = 36.5,"
            + " longitude = 128.5, address = '경북 안동시' WHERE id = ?",
        jobId);
    Map<String, Object> jobBefore = jdbc.queryForMap("SELECT * FROM job_post WHERE id = ?", jobId);
    List<Map<String, Object>> datesBefore =
        jdbc.queryForList(
            "SELECT * FROM job_post_date WHERE job_post_id = ? ORDER BY work_date", jobId);

    JobExecution execution = runAndWait();

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(count("push_subscription", target)).isEqualTo(2);
    assertThat(count("notification", target)).isEqualTo(3);
    assertThat(jdbc.queryForMap("SELECT * FROM job_post WHERE id = ?", jobId)).isEqualTo(jobBefore);
    assertThat(
            jdbc.queryForList(
                "SELECT * FROM job_post_date WHERE job_post_id = ? ORDER BY work_date", jobId))
        .isEqualTo(datesBefore);
    assertThat(purgedAt(target)).isNull();
    assertThat(regionCode(target)).isEqualTo("46");
  }

  @Test
  @DisplayName(
      "[PRV-04] Given 탈퇴 구인자의 공고(설명, 세부 작업, 좌표, 주소, 사진 2장, 문의 답변), When 실행, Then 자유 입력·좌표·사진 행·파일·답변이 지워지고 주소는 삭제된 주소이며 제목·일당·작업일·상태는 그대로다")
  void clearsPostContentAndDeletesStoredFiles() throws IOException {
    long poster = withdrawn("pwb-t3-poster@farm.com");
    long asker = active("pwb-t3-asker@farm.com");
    long jobId = job(poster, "OPEN");
    jdbc.update(
        "UPDATE job_post SET description = '상세 설명', work_detail = 'HARVEST', latitude = 36.5,"
            + " longitude = 128.5, address = '경북 안동시' WHERE id = ?",
        jobId);
    String first = UUID.randomUUID().toString();
    String second = UUID.randomUUID().toString();
    Files.write(UPLOAD_DIR.resolve(first), ImageBytes.PNG);
    Files.write(UPLOAD_DIR.resolve(second), ImageBytes.PNG);
    JobFixture.insertFile(jdbc, jobId, first);
    JobFixture.insertFile(jdbc, jobId, second);
    long questionId =
        JobQuestionFixture.insert(
            jdbc, jobId, asker, "주차 되나요?", LocalDateTime.of(2031, 3, 2, 9, 0));
    JobQuestionFixture.answer(jdbc, questionId, LocalDateTime.of(2031, 3, 3, 9, 0));
    String titleBefore =
        jdbc.queryForObject("SELECT title FROM job_post WHERE id = ?", String.class, jobId);
    int wageBefore =
        jdbc.queryForObject("SELECT daily_wage FROM job_post WHERE id = ?", Integer.class, jobId);
    String statusBefore =
        jdbc.queryForObject("SELECT status FROM job_post WHERE id = ?", String.class, jobId);

    JobExecution execution = runAndWait();

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(
            jdbc.queryForObject(
                "SELECT description FROM job_post WHERE id = ?", String.class, jobId))
        .isNull();
    assertThat(
            jdbc.queryForObject(
                "SELECT work_detail FROM job_post WHERE id = ?", String.class, jobId))
        .isNull();
    assertThat(
            jdbc.queryForObject(
                "SELECT latitude FROM job_post WHERE id = ?", BigDecimal.class, jobId))
        .isNull();
    assertThat(
            jdbc.queryForObject(
                "SELECT longitude FROM job_post WHERE id = ?", BigDecimal.class, jobId))
        .isNull();
    assertThat(
            jdbc.queryForObject("SELECT address FROM job_post WHERE id = ?", String.class, jobId))
        .isEqualTo("삭제된 주소");
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM job_post_file WHERE job_post_id = ?", Integer.class, jobId))
        .isZero();
    assertThat(Files.exists(UPLOAD_DIR.resolve(first))).isFalse();
    assertThat(Files.exists(UPLOAD_DIR.resolve(second))).isFalse();
    assertThat(
            jdbc.queryForObject(
                "SELECT answer FROM job_question WHERE id = ?", String.class, questionId))
        .isNull();
    assertThat(
            jdbc.queryForObject(
                "SELECT answered_at FROM job_question WHERE id = ?",
                LocalDateTime.class,
                questionId))
        .isNull();
    assertThat(jdbc.queryForObject("SELECT title FROM job_post WHERE id = ?", String.class, jobId))
        .isEqualTo(titleBefore);
    assertThat(
            jdbc.queryForObject(
                "SELECT daily_wage FROM job_post WHERE id = ?", Integer.class, jobId))
        .isEqualTo(wageBefore);
    assertThat(
            jdbc.queryForObject(
                "SELECT work_date FROM job_post_date WHERE job_post_id = ?",
                LocalDate.class,
                jobId))
        .isEqualTo(WORK_DATE);
    assertThat(jdbc.queryForObject("SELECT status FROM job_post WHERE id = ?", String.class, jobId))
        .isEqualTo(statusBefore);
  }

  @Test
  @DisplayName(
      "[PRV-04] Given 탈퇴 회원의 구직 글 intro, 쓴 평가 comment, 쓴 문의 content, region_code, When 실행, Then intro·comment가 NULL이고 문의가 삭제된 문의입니다이며 region_code가 NULL이고 받은 평가 rating은 그대로다")
  void clearsFreeTextOfSeekerPostReviewQuestionAndRegion() {
    long target = withdrawn("pwb-t4@farm.com");
    long other = active("pwb-t4-other@farm.com");
    long seekerPost =
        SeekerPostFixture.insert(
            jdbc, target, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(WORK_DATE));
    long jobByOther = job(other, "COMPLETED");
    long application = ApplicationFixture.insert(jdbc, jobByOther, target, "COMPLETED");
    long written =
        ReviewFixture.insert(
            jdbc, application, target, other, 4, LocalDateTime.of(2031, 3, 21, 9, 0));
    long received =
        ReviewFixture.insert(
            jdbc, application, other, target, 5, LocalDateTime.of(2031, 3, 21, 10, 0));
    long question =
        JobQuestionFixture.insert(
            jdbc, jobByOther, target, "몇 시인가요?", LocalDateTime.of(2031, 3, 2, 9, 0));

    JobExecution execution = runAndWait();

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(
            jdbc.queryForObject(
                "SELECT intro FROM seeker_post WHERE id = ?", String.class, seekerPost))
        .isNull();
    assertThat(
            jdbc.queryForObject("SELECT comment FROM review WHERE id = ?", String.class, written))
        .isNull();
    assertThat(
            jdbc.queryForObject(
                "SELECT content FROM job_question WHERE id = ?", String.class, question))
        .isEqualTo("삭제된 문의입니다");
    assertThat(regionCode(target)).isNull();
    assertThat(
            jdbc.queryForObject("SELECT rating FROM review WHERE id = ?", Integer.class, received))
        .isEqualTo(5);
  }

  @Test
  @DisplayName(
      "[PRV-04] Given 탈퇴 구인자의 일 제안 message와 수신 설정, When 실행, Then message가 NULL이고 수신 설정이 없으며 제안 상태와 날짜는 그대로다")
  void clearsOfferMessagesAndNotificationSetting() {
    long poster = withdrawn("pwb-t5-poster@farm.com");
    long worker = active("pwb-t5-worker@farm.com");
    long jobId = job(poster, "OPEN");
    long seekerPost =
        SeekerPostFixture.insert(
            jdbc, worker, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(WORK_DATE));
    long offer = JobOfferFixture.insert(jdbc, jobId, seekerPost, poster, worker, "ACCEPTED");
    setting(poster);
    Map<String, Object> offerBefore =
        jdbc.queryForMap(
            "SELECT status, offered_at, responded_at FROM job_offer WHERE id = ?", offer);
    List<Map<String, Object>> datesBefore =
        jdbc.queryForList(
            "SELECT * FROM job_offer_date WHERE offer_id = ? ORDER BY work_date", offer);

    JobExecution execution = runAndWait();

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(
            jdbc.queryForObject("SELECT message FROM job_offer WHERE id = ?", String.class, offer))
        .isNull();
    assertThat(
            jdbc.queryForMap(
                "SELECT status, offered_at, responded_at FROM job_offer WHERE id = ?", offer))
        .isEqualTo(offerBefore);
    assertThat(
            jdbc.queryForList(
                "SELECT * FROM job_offer_date WHERE offer_id = ? ORDER BY work_date", offer))
        .isEqualTo(datesBefore);
    assertThat(count("notification_setting", poster)).isZero();
  }

  @Test
  @DisplayName(
      "[PRV-04] Given 탈퇴 30일이 지난 회원이 구인자·작업자로 담긴 favorite_worker 행, When PURGE_WITHDRAWN 실행, Then 두 행이 없고 무관한 행은 그대로다")
  void deletesFavoriteWorkerRowsOfWithdrawnMember() {
    long target = withdrawn("pwb-t12-target@farm.com");
    long poster = active("pwb-t12-poster@farm.com");
    long worker = active("pwb-t12-worker@farm.com");
    long asPoster = favorite(target, worker);
    long asWorker = favorite(poster, target);
    long unrelated = favorite(poster, worker);

    JobExecution execution = runAndWait();

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(asPoster).isNotEqualTo(asWorker);
    assertThat(
            jdbc.queryForList(
                "SELECT id FROM favorite_worker WHERE poster_id IN (?, ?, ?)"
                    + " OR worker_id IN (?, ?, ?) ORDER BY id",
                Long.class,
                target,
                poster,
                worker,
                target,
                poster,
                worker))
        .containsExactly(unrelated);
  }

  @Test
  @DisplayName(
      "[PRV-04] Given 탈퇴 회원의 정산·지원·근무, 신고·차단·노쇼 이의의 사유, password 해시, When 실행, Then 모든 행과 해시가 실행 전과 같다")
  void preservesRetainedRowsAndPasswordHash() {
    long target = withdrawn("pwb-t6@farm.com");
    long worker = active("pwb-t6-worker@farm.com");
    long jobId = job(target, "COMPLETED");
    long application = ApplicationFixture.insert(jdbc, jobId, worker, "COMPLETED");
    SettlementFixture.insert(jdbc, application, target, worker, 120000, 1, "UNPAID");
    WorkScheduleFixture.disputed(jdbc, application, worker, target, WORK_DATE);
    ReportFixture.insert(jdbc, worker, target, LocalDateTime.of(2031, 3, 2, 9, 0));
    BlockFixture.active(jdbc, target, worker, worker);
    String passwordBefore =
        jdbc.queryForObject("SELECT password FROM member WHERE id = ?", String.class, target);
    Map<String, List<Map<String, Object>>> before =
        Map.of(
            "settlement",
            jdbc.queryForList(
                "SELECT * FROM settlement WHERE poster_id = ? OR worker_id = ? ORDER BY id",
                target,
                worker),
            "job_application",
            jdbc.queryForList(
                "SELECT * FROM job_application WHERE id = ? ORDER BY id", application),
            "work_schedule",
            jdbc.queryForList(
                "SELECT * FROM work_schedule WHERE application_id = ? ORDER BY id", application),
            "report",
            jdbc.queryForList(
                "SELECT * FROM report WHERE reporter_id = ? OR target_id = ? ORDER BY id",
                worker,
                target),
            "member_block",
            jdbc.queryForList(
                "SELECT * FROM member_block WHERE member_low_id IN (?, ?)"
                    + " OR member_high_id IN (?, ?) ORDER BY id",
                target,
                worker,
                target,
                worker),
            "attendance_dispute",
            jdbc.queryForList(
                "SELECT * FROM attendance_dispute WHERE worker_id = ? OR poster_id = ? ORDER BY id",
                worker,
                target));
    assertThat(before).allSatisfy((table, rows) -> assertThat(rows).as(table).hasSize(1));

    JobExecution execution = runAndWait();

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    Map<String, List<Map<String, Object>>> after =
        Map.of(
            "settlement",
            jdbc.queryForList(
                "SELECT * FROM settlement WHERE poster_id = ? OR worker_id = ? ORDER BY id",
                target,
                worker),
            "job_application",
            jdbc.queryForList(
                "SELECT * FROM job_application WHERE id = ? ORDER BY id", application),
            "work_schedule",
            jdbc.queryForList(
                "SELECT * FROM work_schedule WHERE application_id = ? ORDER BY id", application),
            "report",
            jdbc.queryForList(
                "SELECT * FROM report WHERE reporter_id = ? OR target_id = ? ORDER BY id",
                worker,
                target),
            "member_block",
            jdbc.queryForList(
                "SELECT * FROM member_block WHERE member_low_id IN (?, ?)"
                    + " OR member_high_id IN (?, ?) ORDER BY id",
                target,
                worker,
                target,
                worker),
            "attendance_dispute",
            jdbc.queryForList(
                "SELECT * FROM attendance_dispute WHERE worker_id = ? OR poster_id = ? ORDER BY id",
                worker,
                target));
    assertThat(after).isEqualTo(before);
    assertThat(
            jdbc.queryForObject("SELECT password FROM member WHERE id = ?", String.class, target))
        .isEqualTo(passwordBefore);
  }

  @Test
  @DisplayName(
      "[PRV-04] Given ACTIVE·SUSPENDED 회원과 이미 purged_at이 있는 탈퇴 회원, When 실행, Then 세 회원의 행과 purged_at은 그대로이고 같은 실행의 대조 회원은 파기된다")
  void skipsActiveSuspendedAndAlreadyPurgedMembers() {
    long active = createMember("pwb-t7-active@farm.com", "ACTIVE", null, null);
    long suspended = createMember("pwb-t7-suspended@farm.com", "SUSPENDED", null, null);
    LocalDateTime initialPurgedAt = LocalDateTime.of(2031, 3, 15, 10, 0);
    long alreadyPurged =
        createMember("pwb-t7-purged@farm.com", "WITHDRAWN", WITHDRAWN_AT, initialPurgedAt);
    long control = withdrawn("pwb-t7-control@farm.com");
    seedRows(active);
    seedRows(suspended);
    seedRows(alreadyPurged);
    seedRows(control);
    Map<Long, Map<String, Object>> before =
        Map.of(
            active, snapshotOf(active),
            suspended, snapshotOf(suspended),
            alreadyPurged, snapshotOf(alreadyPurged));

    JobExecution execution = runAndWait();

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    for (long memberId : List.of(active, suspended, alreadyPurged)) {
      assertThat(snapshotOf(memberId)).isEqualTo(before.get(memberId));
    }
    assertThat(purgedAt(alreadyPurged)).isEqualTo(initialPurgedAt);
    assertThat(purgedAt(active)).isNull();
    assertThat(purgedAt(suspended)).isNull();
    assertThat(purgedAt(control)).isNotNull();
    assertThat(count("notification", control)).isZero();
    assertThat(count("push_subscription", control)).isZero();
    assertThat(count("notification_setting", control)).isZero();
  }

  @Test
  @DisplayName(
      "[PRV-04] Given 같은 targetDate, When 두 번 실행, Then 첫 실행 writeCount는 1이고 둘째 실행은 새 실행으로 readCount·writeCount가 0이며 다른 회원의 알림은 남는다")
  void secondRunHasNoTargetsAndKeepsOtherMembersRows() {
    long target = withdrawn("pwb-t8-target@farm.com");
    long other = active("pwb-t8-other@farm.com");
    notification(target);
    notification(other);
    notification(other);

    JobExecution first = runAndWait();

    assertThat(first.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(purgeStep(first.getId()))
        .containsEntry("READ_COUNT", 1L)
        .containsEntry("WRITE_COUNT", 1L);
    LocalDateTime purgedAtBefore = purgedAt(target);
    assertThat(purgedAtBefore).isNotNull();
    doReturn(NEXT_DAY.instant()).when(clock).instant();

    JobExecution second = runAndWait();

    assertThat(second.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(second.getJobInstance().getId()).isNotEqualTo(first.getJobInstance().getId());
    assertThat(purgeStep(second.getId()))
        .containsEntry("READ_COUNT", 0L)
        .containsEntry("WRITE_COUNT", 0L);
    assertThat(purgedAt(target)).isEqualTo(purgedAtBefore);
    assertThat(count("notification", other)).isEqualTo(2);
  }

  @Test
  @DisplayName(
      "[PRV-04] Given id가 작은 회원의 사진 행 삭제가 BusinessException을 계속 던지는 대역, When 실행, Then 그 회원의 모든 변경은 롤백되고 사진 행·파일이 남으며 다른 회원은 파기되고 skip 1건과 WARN 로그가 남고 Step·Job은 COMPLETED다")
  void failedMemberRollsBackAndIsSkipped(CapturedOutput output) throws IOException {
    long failing = withdrawn("pwb-t9-failing@farm.com");
    long other = withdrawn("pwb-t9-other@farm.com");
    assertThat(failing).isLessThan(other);
    long failingJob = job(failing, "OPEN");
    jdbc.update(
        "UPDATE job_post SET description = '상세 설명', address = '경북 안동시' WHERE id = ?", failingJob);
    String stored = UUID.randomUUID().toString();
    Files.write(UPLOAD_DIR.resolve(stored), ImageBytes.PNG);
    JobFixture.insertFile(jdbc, failingJob, stored);
    JobFixture.insertFile(jdbc, failingJob, stored + "-2");
    long worker = active("pwb-t9-worker@farm.com");
    long seekerPost =
        SeekerPostFixture.insert(
            jdbc, worker, "OPEN", LocalDateTime.of(2031, 3, 1, 9, 0), List.of(WORK_DATE));
    long offer = JobOfferFixture.insert(jdbc, failingJob, seekerPost, failing, worker, "OFFERED");
    notification(failing);
    doThrow(new BusinessException(ErrorCode.INVALID_STATE))
        .when(jobMapper)
        .deleteFilesOfPost(failingJob);

    JobExecution execution = runAndWait();

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(purgeStep(execution.getId()))
        .containsEntry("STATUS", "COMPLETED")
        .containsEntry("WRITE_SKIP_COUNT", 1L)
        .containsEntry("WRITE_COUNT", 1L);
    assertThat(
            jdbc.queryForObject(
                "SELECT description FROM job_post WHERE id = ?", String.class, failingJob))
        .isEqualTo("상세 설명");
    assertThat(
            jdbc.queryForObject(
                "SELECT address FROM job_post WHERE id = ?", String.class, failingJob))
        .isEqualTo("경북 안동시");
    assertThat(
            jdbc.queryForObject("SELECT message FROM job_offer WHERE id = ?", String.class, offer))
        .isEqualTo("함께 일해 주세요.");
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM job_post_file WHERE job_post_id = ?",
                Integer.class,
                failingJob))
        .isEqualTo(2);
    assertThat(Files.exists(UPLOAD_DIR.resolve(stored))).isTrue();
    assertThat(purgedAt(failing)).isNull();
    assertThat(regionCode(failing)).isEqualTo("46");
    assertThat(count("notification", failing)).isEqualTo(1);
    assertThat(purgedAt(other)).isNotNull();
    assertThat(output.getOut())
        .containsPattern(
            "WARN .*PurgeWithdrawnSkipListener - 탈퇴 회원 파기를 건너뜁니다\\. memberId=%d, code=INVALID_STATE"
                .formatted(failing));
  }

  @Test
  @DisplayName(
      "[PRV-04] Given 읽은 뒤 잠글 때는 이미 대상이 아닌 회원과 대상 회원, When 실행, Then 앞 회원은 그대로이고 writeCount는 파기한 회원 1이다")
  void memberNoLongerTargetAtLockIsNotCounted() {
    long gone = withdrawn("pwb-t11-gone@farm.com");
    long other = withdrawn("pwb-t11-other@farm.com");
    notification(gone);
    doReturn(null).when(memberMapper).lockForPurge(eq(gone), any());

    JobExecution execution = runAndWait();

    assertThat(purgeStep(execution.getId()))
        .containsEntry("STATUS", "COMPLETED")
        .containsEntry("READ_COUNT", 2L)
        .containsEntry("WRITE_COUNT", 1L)
        .containsEntry("WRITE_SKIP_COUNT", 0L);
    assertThat(count("notification", gone)).isEqualTo(1);
    assertThat(purgedAt(gone)).isNull();
    assertThat(purgedAt(other)).isNotNull();
  }

  @Test
  @DisplayName(
      "[PRV-04] Given 파기 대상 회원의 공고에 지원한 작업자, When 배치 실행 뒤 GET /api/applications/mine, Then 지원 행과 공고 제목이 그대로 나오고 오류가 없다")
  void workerStillSeesApplicationAfterPurge() throws Exception {
    long poster = withdrawn("pwb-t10-poster@farm.com");
    long worker = active("pwb-t10-worker@farm.com");
    long jobId = job(poster, "OPEN");
    long application =
        ApplicationFixture.insert(
            jdbc, jobId, worker, "APPLIED", LocalDateTime.of(2031, 3, 31, 9, 0));
    MockHttpSession session = login("pwb-t10-worker@farm.com");

    JobExecution execution = runAndWait();

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(purgedAt(poster)).isNotNull();
    mockMvc
        .perform(get("/api/applications/mine").session(session))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].id").value(application))
        .andExpect(jsonPath("$.content[0].job.title").value("사과 수확 일손"));
  }

  private JobExecution runAndWait() {
    BatchExecutionItem item = launcher.run(TARGET);
    BatchFixture.awaitIdle(jobRepository, batchTaskExecutor);
    JobExecution execution = jobRepository.getJobExecution(item.id());
    assertThat(execution).isNotNull();
    return execution;
  }

  private long withdrawn(String email) {
    return createMember(email, "WITHDRAWN", WITHDRAWN_AT, null);
  }

  private long active(String email) {
    return createMember(email, "ACTIVE", null, null);
  }

  private long createMember(
      String email, String status, LocalDateTime withdrawnAt, LocalDateTime purgedAt) {
    long id = MemberFixture.insert(jdbc, passwordEncoder, email, "USER", status);
    jdbc.update(
        "UPDATE member SET withdrawn_at = ?, purged_at = ?, region_code = ? WHERE id = ?",
        withdrawnAt,
        purgedAt,
        "46",
        id);
    return id;
  }

  private long job(long posterId, String status) {
    return JobFixture.insert(jdbc, posterId, status, CREATED_AT, List.of(WORK_DATE));
  }

  private void seedRows(long memberId) {
    notification(memberId);
    subscription(memberId, 0);
    setting(memberId);
    long jobId = job(memberId, "OPEN");
    jdbc.update(
        "UPDATE job_post SET description = '상세 설명', address = '경북 안동시' WHERE id = ?", jobId);
    JobFixture.insertFile(jdbc, jobId, "pwb-file-" + memberId);
  }

  private Map<String, Object> snapshotOf(long memberId) {
    Map<String, Object> snapshot = new LinkedHashMap<>();
    snapshot.put(
        "member",
        jdbc.queryForMap(
            "SELECT status, region_code, purged_at, updated_at FROM member WHERE id = ?",
            memberId));
    snapshot.put(
        "notifications",
        jdbc.queryForList("SELECT * FROM notification WHERE member_id = ? ORDER BY id", memberId));
    snapshot.put(
        "subscriptions",
        jdbc.queryForList(
            "SELECT * FROM push_subscription WHERE member_id = ? ORDER BY id", memberId));
    snapshot.put(
        "settings",
        jdbc.queryForList("SELECT * FROM notification_setting WHERE member_id = ?", memberId));
    snapshot.put(
        "jobs",
        jdbc.queryForList("SELECT * FROM job_post WHERE poster_id = ? ORDER BY id", memberId));
    snapshot.put(
        "files",
        jdbc.queryForList(
            "SELECT f.* FROM job_post_file f JOIN job_post j ON j.id = f.job_post_id"
                + " WHERE j.poster_id = ? ORDER BY f.id",
            memberId));
    return snapshot;
  }

  private void notification(long memberId) {
    jdbc.update(
        "INSERT INTO notification (member_id, type, message, job_post_id, created_at)"
            + " VALUES (?, 'JOB_HIDDEN', '메시지', 1, ?)",
        memberId,
        NOW);
  }

  private void subscription(long memberId, int index) {
    jdbc.update(
        "INSERT INTO push_subscription (member_id, endpoint, p256dh, auth, created_at, updated_at)"
            + " VALUES (?, ?, 'p256dh', 'auth', ?, ?)",
        memberId,
        "https://fcm.googleapis.com/pwb-" + memberId + "-" + index,
        NOW,
        NOW);
  }

  private void setting(long memberId) {
    jdbc.update(
        "INSERT INTO notification_setting (member_id, push_enabled, updated_at)"
            + " VALUES (?, TRUE, ?)",
        memberId,
        NOW);
  }

  private long favorite(long posterId, long workerId) {
    jdbc.update(
        "INSERT INTO favorite_worker (poster_id, worker_id, created_at) VALUES (?, ?, ?)",
        posterId,
        workerId,
        NOW);
    return jdbc.queryForObject(
        "SELECT id FROM favorite_worker WHERE poster_id = ? AND worker_id = ?",
        Long.class,
        posterId,
        workerId);
  }

  private int count(String table, long memberId) {
    return jdbc.queryForObject(
        "SELECT COUNT(*) FROM " + table + " WHERE member_id = ?", Integer.class, memberId);
  }

  private LocalDateTime purgedAt(long memberId) {
    return jdbc.queryForObject(
        "SELECT purged_at FROM member WHERE id = ?", LocalDateTime.class, memberId);
  }

  private String regionCode(long memberId) {
    return jdbc.queryForObject(
        "SELECT region_code FROM member WHERE id = ?", String.class, memberId);
  }

  private Map<String, Object> purgeStep(long executionId) {
    return jdbc.queryForMap(
        "SELECT STATUS, READ_COUNT, WRITE_COUNT, WRITE_SKIP_COUNT FROM BATCH_STEP_EXECUTION"
            + " WHERE JOB_EXECUTION_ID = ? AND STEP_NAME = 'PURGE_WITHDRAWN'",
        executionId);
  }

  private MockHttpSession login(String email) throws Exception {
    return (MockHttpSession)
        mockMvc
            .perform(
                withToken(post("/api/auth/login"))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, PASSWORD)))
            .andExpect(status().isOk())
            .andReturn()
            .getRequest()
            .getSession(false);
  }

  private void deleteTestRows() {
    List<Long> ids =
        jdbc.queryForList("SELECT id FROM member WHERE email LIKE 'pwb-%@farm.com'", Long.class);
    if (ids.isEmpty()) {
      return;
    }
    String inIds = String.join(",", ids.stream().map(String::valueOf).toList());
    String jobIds = "SELECT id FROM job_post WHERE poster_id IN (" + inIds + ")";
    String applicationIds =
        "SELECT id FROM job_application WHERE applicant_id IN ("
            + inIds
            + ") OR job_post_id IN ("
            + jobIds
            + ")";
    String offerIds =
        "SELECT id FROM job_offer WHERE poster_id IN ("
            + inIds
            + ") OR worker_id IN ("
            + inIds
            + ") OR job_post_id IN ("
            + jobIds
            + ")";
    String seekerIds = "SELECT id FROM seeker_post WHERE member_id IN (" + inIds + ")";
    jdbc.update("DELETE FROM notification_outbox WHERE member_id IN (" + inIds + ")");
    jdbc.update("DELETE FROM notification WHERE member_id IN (" + inIds + ")");
    jdbc.update("DELETE FROM push_subscription WHERE member_id IN (" + inIds + ")");
    jdbc.update("DELETE FROM notification_setting WHERE member_id IN (" + inIds + ")");
    jdbc.update(
        "DELETE FROM report WHERE reporter_id IN ("
            + inIds
            + ") OR target_id IN ("
            + inIds
            + ") OR admin_id IN ("
            + inIds
            + ")");
    jdbc.update(
        "DELETE FROM attendance_dispute WHERE worker_id IN ("
            + inIds
            + ") OR poster_id IN ("
            + inIds
            + ")");
    jdbc.update(
        "DELETE FROM settlement WHERE poster_id IN ("
            + inIds
            + ") OR worker_id IN ("
            + inIds
            + ")");
    jdbc.update(
        "DELETE FROM review WHERE reviewer_id IN ("
            + inIds
            + ") OR reviewee_id IN ("
            + inIds
            + ")");
    jdbc.update("DELETE FROM work_schedule WHERE application_id IN (" + applicationIds + ")");
    jdbc.update(
        "DELETE FROM job_application_date WHERE application_id IN (" + applicationIds + ")");
    jdbc.update(
        "DELETE FROM job_application WHERE applicant_id IN ("
            + inIds
            + ") OR job_post_id IN ("
            + jobIds
            + ")");
    jdbc.update("DELETE FROM job_offer_date WHERE offer_id IN (" + offerIds + ")");
    jdbc.update(
        "DELETE FROM job_offer WHERE poster_id IN ("
            + inIds
            + ") OR worker_id IN ("
            + inIds
            + ") OR job_post_id IN ("
            + jobIds
            + ")");
    jdbc.update(
        "DELETE FROM job_question WHERE asker_id IN ("
            + inIds
            + ") OR job_post_id IN ("
            + jobIds
            + ")");
    jdbc.update("DELETE FROM job_post_file WHERE job_post_id IN (" + jobIds + ")");
    jdbc.update("DELETE FROM job_post_date WHERE job_post_id IN (" + jobIds + ")");
    jdbc.update(
        "DELETE FROM member_block WHERE member_low_id IN ("
            + inIds
            + ") OR member_high_id IN ("
            + inIds
            + ") OR blocked_by IN ("
            + inIds
            + ") OR released_by IN ("
            + inIds
            + ")");
    jdbc.update("DELETE FROM job_post WHERE poster_id IN (" + inIds + ")");
    jdbc.update("DELETE FROM seeker_post_date WHERE seeker_post_id IN (" + seekerIds + ")");
    jdbc.update(
        "DELETE FROM seeker_post WHERE member_id IN ("
            + inIds
            + ") OR hidden_by IN ("
            + inIds
            + ")");
    jdbc.update(
        "DELETE FROM grade_history WHERE member_id IN ("
            + inIds
            + ") OR changed_by IN ("
            + inIds
            + ")");
    jdbc.update(
        "DELETE FROM member_history WHERE member_id IN ("
            + inIds
            + ") OR admin_id IN ("
            + inIds
            + ")");
    jdbc.update(
        "DELETE FROM favorite_worker WHERE poster_id IN ("
            + inIds
            + ") OR worker_id IN ("
            + inIds
            + ")");
    jdbc.update("DELETE FROM member WHERE id IN (" + inIds + ")");
  }
}
