package com.farmlink.job;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.job.dto.JobInputRules;
import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.ImageBytes;
import com.farmlink.support.JobFixture;
import com.farmlink.support.JobOfferFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SeekerPostFixture;
import com.farmlink.support.SettlementFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import com.farmlink.support.WorkScheduleFixture;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class JobUpdateApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;

  private long posterId;
  private long workerId;
  private LocalDate today;
  private MockHttpSession poster;
  private MockHttpSession other;
  private MockHttpSession admin;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
    today = LocalDate.now(clock);
    posterId = MemberFixture.insert(jdbc, encoder, "poster@farm.com", "USER", "ACTIVE");
    workerId = MemberFixture.insert(jdbc, encoder, "worker@farm.com", "USER", "ACTIVE");
    MemberFixture.insert(jdbc, encoder, "other@farm.com", "USER", "ACTIVE");
    MemberFixture.insert(jdbc, encoder, "admin@farm.com", "ADMIN", "ACTIVE");
    poster = login("poster@farm.com");
    other = login("other@farm.com");
    admin = login("admin@farm.com");
  }

  @Test
  @DisplayName("[JOB-01] OPEN 공고의 설명을 구인자가 수정하면 200이고 status가 OPEN이며 검색에 계속 나온다")
  void updatingOpenKeepsOpenAndSearchable() throws Exception {
    long id = job("OPEN");

    update(id, poster, "{\"description\":\"보완한 설명\"}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("OPEN"))
        .andExpect(jsonPath("$.description").value("보완한 설명"));

    assertThat(column(id, "status")).isEqualTo("OPEN");
    mockMvc
        .perform(get("/api/jobs"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id").value(contains((int) id)));
  }

  @Test
  @DisplayName("[JOB-01] 진행 중 지원이 없는 OPEN 공고의 일당과 작업일을 수정하면 200 OPEN이고 값이 바뀐다")
  void updatesWageAndWorkDatesOfOpen() throws Exception {
    long id = job("OPEN");
    LocalDate day = today.plusDays(4);

    update(id, poster, "{\"dailyWage\":130000,\"workDates\":[\"%s\"]}".formatted(day))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("OPEN"))
        .andExpect(jsonPath("$.dailyWage").value(130000));

    assertThat(column(id, "status")).isEqualTo("OPEN");
    assertThat(column(id, "daily_wage")).isEqualTo("130000");
    assertThat(column(id, "first_work_date")).isEqualTo(day.toString());
  }

  @Test
  @DisplayName(
      "[JOB-01] 첫 작업일이 오늘인 OPEN 공고의 일당만 수정하면 요청에 workDates가 없어 기존 작업일을 다시 검사하지 않으므로 200 OPEN이다")
  void doesNotRecheckExistingWorkDates() throws Exception {
    long id = JobFixture.insert(jdbc, posterId, "OPEN", created(), List.of(today));

    update(id, poster, "{\"dailyWage\":130000}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("OPEN"));

    assertThat(column(id, "daily_wage")).isEqualTo("130000");
  }

  @Test
  @DisplayName("[JOB-01] (E-04) APPLIED 지원이 있는 OPEN 공고의 description만 수정하면 200이고 OPEN이다")
  void descriptionOnOpenWithActiveApplicationStaysOpen() throws Exception {
    long id = job("OPEN");
    ApplicationFixture.insert(jdbc, id, workerId, "APPLIED");

    update(id, poster, "{\"description\":\"설명 변경\"}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("OPEN"))
        .andExpect(jsonPath("$.description").value("설명 변경"));

    assertThat(column(id, "status")).isEqualTo("OPEN");
    assertThat(column(id, "description")).isEqualTo("설명 변경");
  }

  @Test
  @DisplayName(
      "[JOB-01] (E-04) ACCEPTED 지원만 있는 OPEN 공고에 기존과 같은 headcount를 보내면 409 INVALID_STATE이고 DB가 그대로다")
  void sameHeadcountWithAcceptedApplicationIsConflict() throws Exception {
    long id = job("OPEN");
    jdbc.update("UPDATE job_post SET headcount = 3 WHERE id = ?", id);
    jdbc.update("UPDATE job_post_date SET accepted_count = 1 WHERE job_post_id = ?", id);
    ApplicationFixture.insert(jdbc, id, workerId, "ACCEPTED");

    update(id, poster, "{\"headcount\":3}")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));

    assertThat(column(id, "status")).isEqualTo("OPEN");
    assertThat(column(id, "headcount")).isEqualTo("3");
  }

  @Test
  @DisplayName("[JOB-01] workDates 요소가 null이면 400 INVALID_INPUT, field workDates[0], 문구 REQUIRED다")
  void nullWorkDateElement() throws Exception {
    long id = job("OPEN");

    update(id, poster, "{\"workDates\":[null]}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("workDates[0]"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(JobInputRules.REQUIRED));
  }

  @Test
  @DisplayName("[JOB-01] (E-04) description을 null로 보내면 값을 지운다")
  void nullDescriptionClears() throws Exception {
    long id = job("OPEN");
    jdbc.update("UPDATE job_post SET description = '지울 설명' WHERE id = ?", id);

    update(id, poster, "{\"description\":null}").andExpect(status().isOk());

    assertThat(column(id, "description")).isNull();
    assertThat(column(id, "status")).isEqualTo("OPEN");
  }

  @Test
  @DisplayName("[JOB-01] (E-04) 빈 본문 {}으로 수정하면 400 INVALID_INPUT이다")
  void emptyBodyIsInvalidInput() throws Exception {
    long id = job("OPEN");

    update(id, poster, "{}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors").isEmpty());
  }

  @Test
  @DisplayName("[JOB-01] (E-08) OPEN 공고를 오늘 날짜가 든 workDates로 수정하면 400 workDates다")
  void todayInWorkDatesIsRejected() throws Exception {
    long id = job("OPEN");

    update(id, poster, "{\"workDates\":[\"%s\"]}".formatted(today))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("workDates"))
        .andExpect(
            jsonPath("$.fieldErrors[0].message").value(JobInputRules.WORK_DATES_RANGE_MESSAGE));
  }

  @Test
  @DisplayName(
      "[JOB-01] OPEN 공고의 workDates를 새 3개로 수정하면 job_post_date가 바뀌고 first·last_work_date가 다시 계산된다")
  void replacesWorkDates() throws Exception {
    long id = job("OPEN");
    LocalDate d1 = today.plusDays(5);
    LocalDate d2 = today.plusDays(3);
    LocalDate d3 = today.plusDays(9);

    update(id, poster, "{\"workDates\":[\"%s\",\"%s\",\"%s\"]}".formatted(d1, d2, d3))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.workDates.length()").value(3));

    assertThat(
            jdbc.queryForList(
                "SELECT work_date FROM job_post_date WHERE job_post_id = ? ORDER BY work_date",
                LocalDate.class,
                id))
        .containsExactly(d2, d1, d3);
    assertThat(
            jdbc.queryForObject(
                "SELECT first_work_date FROM job_post WHERE id = ?", LocalDate.class, id))
        .isEqualTo(d2);
    assertThat(
            jdbc.queryForObject(
                "SELECT last_work_date FROM job_post WHERE id = ?", LocalDate.class, id))
        .isEqualTo(d3);
  }

  @Test
  @DisplayName("[JOB-01] PRD 6절 범위를 벗어난 headcount로 수정하면 400 INVALID_INPUT, field headcount다")
  void headcountOutOfRange() throws Exception {
    long id = job("OPEN");

    update(id, poster, "{\"headcount\":51}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("headcount"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(JobInputRules.HEADCOUNT_MESSAGE));
  }

  @Test
  @DisplayName("[JOB-01] NULL을 허용하지 않는 title에 null을 주면 400 INVALID_INPUT, field title이다")
  void nullTitleIsInvalid() throws Exception {
    long id = job("OPEN");

    update(id, poster, "{\"title\":null}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("title"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(JobInputRules.REQUIRED));
  }

  @Test
  @DisplayName("[JOB-01] 지원이 없는 OPEN 공고의 startTime만 수정하면 200이고 새 시작 시간이 응답에 있다")
  void updatesStartTimeOnly() throws Exception {
    long id = job("OPEN");

    update(id, poster, "{\"startTime\":\"18:00\"}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.startTime").value("18:00"))
        .andExpect(jsonPath("$.endTime").doesNotExist());
  }

  @Test
  @DisplayName("[JOB-01] APPLIED 지원이 있는 공고에 같은 startTime을 PATCH하면 409 INVALID_STATE다")
  void sameStartTimeWithAppliedIsConflict() throws Exception {
    long id = job("OPEN");
    ApplicationFixture.insert(jdbc, id, workerId, "APPLIED");

    update(id, poster, "{\"startTime\":\"08:00\"}")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));
  }

  @Test
  @DisplayName("[JOB-01] 활성이 아닌 공통코드로 수정하면 400 INVALID_INPUT, field regionCode다")
  void unknownRegionCode() throws Exception {
    long id = job("OPEN");

    update(id, poster, "{\"regionCode\":\"ZZ\"}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("regionCode"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value("선택할 수 없는 값입니다. 목록에서 다시 고르세요."));
  }

  @Test
  @DisplayName("[JOB-01] 일당 단위가 맞지 않으면 400 INVALID_INPUT, field dailyWage다")
  void dailyWageUnit() throws Exception {
    long id = job("OPEN");

    update(id, poster, "{\"dailyWage\":120500}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("dailyWage"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(JobInputRules.DAILY_WAGE_MESSAGE));
  }

  @Test
  @DisplayName("[JOB-01] 다른 회원의 OPEN 공고를 수정하면 403 FORBIDDEN이다")
  void othersOpenJobIsForbidden() throws Exception {
    long id = job("OPEN");

    update(id, other, "{\"description\":\"x\"}")
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
  }

  @Test
  @DisplayName("[JOB-01] (D12) 다른 회원의 HIDDEN 공고를 수정하면 404 NOT_FOUND다")
  void othersHiddenJobIsNotFound() throws Exception {
    long id = job("HIDDEN");

    update(id, other, "{\"description\":\"x\"}")
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName(
      "[JOB-01] 진행 중 지원이나 OFFERED 제안이 있는 OPEN 공고의 설명·사진 외 항목을 수정하면 409 INVALID_STATE이고 설명만 수정하면 200 OPEN이다")
  void offeredOfferRestrictsEdit() throws Exception {
    long id = job("OPEN");
    long seekerPostId =
        SeekerPostFixture.insert(jdbc, workerId, "OPEN", created(), List.of(today.plusDays(10)));
    JobOfferFixture.insert(jdbc, id, seekerPostId, posterId, workerId, "OFFERED");

    update(id, poster, "{\"dailyWage\":130000}")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));
    update(id, poster, "{\"description\":\"설명만 수정\"}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("OPEN"));

    assertThat(column(id, "daily_wage")).isEqualTo("120000");
  }

  @Test
  @DisplayName("[JOB-01] HIDDEN 공고를 구인자가 수정·삭제·사진 추가·사진 삭제하면 모두 409 INVALID_STATE다")
  void hiddenJobCannotBeChanged() throws Exception {
    long id = job("HIDDEN");
    long fileId = JobFixture.insertFile(jdbc, id, "hidden-" + id);

    update(id, poster, "{\"description\":\"x\"}")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));
    mockMvc
        .perform(withToken(delete("/api/jobs/{id}", id)).session(poster))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));
    mockMvc
        .perform(
            withToken(
                    multipart("/api/jobs/{id}/files", id)
                        .file(new MockMultipartFile("file", "a.png", "image/png", ImageBytes.PNG)))
                .session(poster))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));
    mockMvc
        .perform(withToken(delete("/api/jobs/{id}/files/{fileId}", id, fileId)).session(poster))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));

    assertThat(column(id, "status")).isEqualTo("HIDDEN");
  }

  @Test
  @DisplayName("[JOB-01] ADMIN 로그인으로 수정하면 403 FORBIDDEN이다")
  void adminIsForbidden() throws Exception {
    long id = job("OPEN");

    update(id, admin, "{\"description\":\"x\"}")
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
  }

  @Test
  @DisplayName(
      "[JOB-01] (E-04) 취소된 지원만 있는 OPEN 공고의 작업일을 바꿔 수정하면 새 job_post_date 행의 수락 인원이 0이고 취소된 지원의 job_application_date는 그대로다")
  void workDateReplacementKeepsCanceledApplicationDates() throws Exception {
    LocalDate oldDay = today.plusDays(10);
    long id = job("OPEN");
    long applicationId = ApplicationFixture.insert(jdbc, id, workerId, "CANCELED");
    long otherJob = JobFixture.insert(jdbc, posterId, "OPEN", created(), List.of(today));
    long otherApplication = ApplicationFixture.insert(jdbc, otherJob, workerId, "CANCELED");
    WorkScheduleFixture.attended(jdbc, otherApplication, workerId, today, "POSTER");
    LocalDate newDay = today.plusDays(12);

    update(id, poster, "{\"workDates\":[\"%s\"]}".formatted(newDay)).andExpect(status().isOk());

    assertThat(
            jdbc.queryForList(
                "SELECT accepted_count FROM job_post_date WHERE job_post_id = ?",
                Integer.class,
                id))
        .containsExactly(0);
    assertThat(
            jdbc.queryForList(
                "SELECT work_date FROM job_post_date WHERE job_post_id = ?", String.class, id))
        .containsExactly(newDay.toString());
    assertThat(
            jdbc.queryForList(
                "SELECT work_date FROM job_application_date WHERE application_id = ?",
                String.class,
                applicationId))
        .containsExactly(oldDay.toString());
  }

  @Test
  @DisplayName(
      "[JOB-01] (E-04) 첫 작업일 당일의 OPEN 공고에 COMPLETED 지원만 있으면 작업일을 바꾸는 수정은 409 INVALID_STATE이고 수락 인원은 그대로이며 설명만 바꾸면 200이다")
  void finishedApplicationBlocksWorkDateChange() throws Exception {
    long id = JobFixture.insert(jdbc, posterId, "OPEN", created(), List.of(today));
    ApplicationFixture.insert(jdbc, id, workerId, "COMPLETED");
    jdbc.update("UPDATE job_post_date SET accepted_count = 1 WHERE job_post_id = ?", id);

    update(id, poster, "{\"workDates\":[\"%s\"]}".formatted(today.plusDays(3)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));
    update(id, poster, "{\"description\":\"설명만 바꿉니다\"}").andExpect(status().isOk());

    assertThat(
            jdbc.queryForList(
                "SELECT accepted_count FROM job_post_date WHERE job_post_id = ?",
                Integer.class,
                id))
        .containsExactly(1);
  }

  @ParameterizedTest
  @ValueSource(strings = {"ATTENDED", "NO_SHOW"})
  @DisplayName(
      "[JOB-01] (E-04) 취소된 지원에 출근이나 노쇼로 처리한 근무가 남은 공고는 작업일을 바꾸는 수정이 409 INVALID_STATE이고 작업일이 그대로이며 제목만 바꾸면 200이다")
  void canceledApplicationWithWorkBlocksWorkDateChange(String attendance) throws Exception {
    long id = JobFixture.insert(jdbc, posterId, "OPEN", created(), List.of(today));
    long applicationId = ApplicationFixture.insert(jdbc, id, workerId, "CANCELED");
    if (attendance.equals("ATTENDED")) {
      WorkScheduleFixture.attended(jdbc, applicationId, workerId, today, "POSTER");
      SettlementFixture.insert(jdbc, applicationId, posterId, workerId, 120000, 1, "UNPAID");
    } else {
      WorkScheduleFixture.noShow(jdbc, applicationId, workerId, today);
    }

    update(id, poster, "{\"workDates\":[\"%s\"]}".formatted(today.plusDays(3)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));
    update(id, poster, "{\"title\":\"제목만 바꿉니다\"}").andExpect(status().isOk());

    assertThat(
            jdbc.queryForList(
                "SELECT work_date FROM job_post_date WHERE job_post_id = ?", String.class, id))
        .containsExactly(today.toString());
  }

  @Test
  @DisplayName(
      "[JOB-01] (E-04, D250) 첫 작업일 당일의 OPEN 공고에 같은 날짜의 COMPLETED 지원 2건이 있으면 모집 인원을 1로 줄이는 수정은 409 INVALID_STATE이고 모집 인원은 2 그대로이며 3으로 늘리면 200이다")
  void headcountBelowAcceptedIsConflict() throws Exception {
    long id = JobFixture.insert(jdbc, posterId, "OPEN", created(), List.of(today));
    jdbc.update("UPDATE job_post SET headcount = 2 WHERE id = ?", id);
    long second = MemberFixture.insert(jdbc, encoder, "jup-worker2@farm.com", "USER", "ACTIVE");
    ApplicationFixture.insert(jdbc, id, workerId, "COMPLETED");
    ApplicationFixture.insert(jdbc, id, second, "COMPLETED");
    jdbc.update("UPDATE job_post_date SET accepted_count = 2 WHERE job_post_id = ?", id);

    update(id, poster, "{\"headcount\":1}")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));
    assertThat(column(id, "headcount")).isEqualTo("2");

    update(id, poster, "{\"headcount\":3}").andExpect(status().isOk());
    assertThat(column(id, "headcount")).isEqualTo("3");
  }

  @Test
  @DisplayName("[JOB-01] 좌표가 있는 공고의 제목만 PATCH하면 200이고 좌표는 응답과 행에서 그대로다")
  void keepsLocationWhenOnlyTitleChanges() throws Exception {
    long id = job("OPEN");
    jdbc.update("UPDATE job_post SET latitude = 35.1, longitude = 127.6 WHERE id = ?", id);

    update(id, poster, "{\"title\":\"제목만 바꿉니다\"}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.latitude").value(35.1))
        .andExpect(jsonPath("$.longitude").value(127.6));

    assertThat(column(id, "latitude")).isEqualTo("35.100000");
    assertThat(column(id, "longitude")).isEqualTo("127.600000");
  }

  @Test
  @DisplayName("[JOB-01] 지원이 없는 OPEN 공고에 좌표 두 값만 PATCH하면 200이고 새 좌표가 응답에 있다")
  void updatesLocation() throws Exception {
    long id = job("OPEN");

    update(id, poster, "{\"latitude\":35.123456,\"longitude\":127.654321}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.latitude").value(35.123456))
        .andExpect(jsonPath("$.longitude").value(127.654321));
  }

  @Test
  @DisplayName(
      "[JOB-01] latitude만 PATCH하면 400 INVALID_INPUT(field longitude)이고 latitude를 null로 보내면 field latitude다")
  void rejectsHalfOrNullLocation() throws Exception {
    long id = job("OPEN");

    update(id, poster, "{\"latitude\":35.1}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("longitude")))
        .andExpect(jsonPath("$.fieldErrors[*].message").value(contains(JobInputRules.REQUIRED)));
    update(id, poster, "{\"latitude\":null,\"longitude\":127.6}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("latitude")))
        .andExpect(jsonPath("$.fieldErrors[*].message").value(contains(JobInputRules.REQUIRED)));
  }

  @Test
  @DisplayName(
      "[JOB-01] APPLIED 지원이 있는 공고와 OFFERED 제안이 있는 공고에 같은 좌표를 PATCH하면 409 INVALID_STATE이고 설명만 PATCH하면 200이다")
  void locationIsRestricted() throws Exception {
    long applied = job("OPEN");
    jdbc.update("UPDATE job_post SET latitude = 35.1, longitude = 127.6 WHERE id IN (?)", applied);
    ApplicationFixture.insert(jdbc, applied, workerId, "APPLIED");
    long offered = job("OPEN");
    jdbc.update("UPDATE job_post SET latitude = 35.1, longitude = 127.6 WHERE id = ?", offered);
    long seekerPostId =
        SeekerPostFixture.insert(jdbc, workerId, "OPEN", created(), List.of(today.plusDays(10)));
    JobOfferFixture.insert(jdbc, offered, seekerPostId, posterId, workerId, "OFFERED");

    for (long id : new long[] {applied, offered}) {
      update(id, poster, "{\"latitude\":35.1,\"longitude\":127.6}")
          .andExpect(status().isConflict())
          .andExpect(jsonPath("$.code").value("INVALID_STATE"));
      update(id, poster, "{\"description\":\"설명만\"}").andExpect(status().isOk());
    }
  }

  @Test
  @DisplayName("[JOB-01] 지원이 없는 OPEN 공고의 세부 작업만 PATCH하면 200이고 null을 보내면 지워진다")
  void updatesAndClearsWorkDetail() throws Exception {
    long id = job("OPEN");

    update(id, poster, "{\"workDetail\":\" 드론 방제 \"}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.workDetail").value("드론 방제"));
    assertThat(column(id, "work_detail")).isEqualTo("드론 방제");

    update(id, poster, "{\"workDetail\":null}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.workDetail").value(org.hamcrest.Matchers.nullValue()));
    assertThat(column(id, "work_detail")).isNull();
  }

  @Test
  @DisplayName("[JOB-01] 세부 작업이 상한을 1자 넘으면 400 INVALID_INPUT(workDetail)이다")
  void workDetailTooLong() throws Exception {
    long id = job("OPEN");

    update(id, poster, "{\"workDetail\":\"" + "가".repeat(31) + "\"}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.fieldErrors[0].field").value("workDetail"));
  }

  @Test
  @DisplayName(
      "[JOB-01] APPLIED 지원이 있는 공고와 OFFERED 제안이 있는 공고에 같은 workDetail을 PATCH하면 409 INVALID_STATE이고 설명만 PATCH하면 200이다")
  void workDetailIsRestricted() throws Exception {
    long applied = job("OPEN");
    jdbc.update("UPDATE job_post SET work_detail = '소 백신접종' WHERE id = ?", applied);
    ApplicationFixture.insert(jdbc, applied, workerId, "APPLIED");
    long offered = job("OPEN");
    jdbc.update("UPDATE job_post SET work_detail = '소 백신접종' WHERE id = ?", offered);
    long seekerPostId =
        SeekerPostFixture.insert(jdbc, workerId, "OPEN", created(), List.of(today.plusDays(10)));
    JobOfferFixture.insert(jdbc, offered, seekerPostId, posterId, workerId, "OFFERED");

    for (long id : new long[] {applied, offered}) {
      update(id, poster, "{\"workDetail\":\"소 백신접종\"}")
          .andExpect(status().isConflict())
          .andExpect(jsonPath("$.code").value("INVALID_STATE"));
      update(id, poster, "{\"description\":\"설명만\"}").andExpect(status().isOk());
    }
  }

  @Test
  @DisplayName("[JOB-01] 좌표가 NULL인 옛 공고의 제목만 PATCH하면 200이고 좌표는 NULL이며 두 좌표를 함께 PATCH하면 채워진다")
  void legacyJobWithoutLocation() throws Exception {
    long id = job("OPEN");

    update(id, poster, "{\"title\":\"제목만 바꿉니다\"}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.latitude").value(org.hamcrest.Matchers.nullValue()))
        .andExpect(jsonPath("$.longitude").value(org.hamcrest.Matchers.nullValue()));
    assertThat(column(id, "latitude")).isNull();

    update(id, poster, "{\"latitude\":35.1,\"longitude\":127.6}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.latitude").value(35.1));
    assertThat(column(id, "longitude")).isEqualTo("127.600000");
  }

  @Test
  @DisplayName("[JOB-01] 끝나는 시간이 없는 옛 공고의 설명만 PATCH하면 200이고 끝나는 시간은 그대로 없다")
  void legacyJobWithoutEndTime() throws Exception {
    long id = job("OPEN");

    update(id, poster, "{\"description\":\"설명만 바꿉니다\"}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.description").value("설명만 바꿉니다"))
        .andExpect(jsonPath("$.endTime").value(org.hamcrest.Matchers.nullValue()))
        .andExpect(jsonPath("$.workMinutes").value(org.hamcrest.Matchers.nullValue()));

    assertThat(column(id, "description")).isEqualTo("설명만 바꿉니다");
    assertThat(column(id, "end_time")).isNull();
  }

  @Test
  @DisplayName("[JOB-01] 지원이 없는 시급 공고의 끝나는 시간만 PATCH하면 하루 급여가 새 시간으로 다시 계산된다")
  void recomputesDailyWageWhenEndTimeChanges() throws Exception {
    long id = hourlyJob();

    update(id, poster, "{\"endTime\":\"14:00\"}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.endTime").value("14:00"))
        .andExpect(jsonPath("$.workMinutes").value(300))
        .andExpect(jsonPath("$.hourlyWage").value(12_000))
        .andExpect(jsonPath("$.dailyWage").value(60_000));

    assertThat(column(id, "daily_wage")).isEqualTo("60000");
  }

  @Test
  @DisplayName("[JOB-01] 시급 공고에 dailyWage만 PATCH하면 일당 공고가 되고 hourlyWage가 null이다")
  void dailyWageTurnsHourlyJobIntoDaily() throws Exception {
    long id = hourlyJob();

    update(id, poster, "{\"dailyWage\":70000}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.dailyWage").value(70_000))
        .andExpect(jsonPath("$.hourlyWage").value(org.hamcrest.Matchers.nullValue()));

    assertThat(column(id, "hourly_wage")).isNull();
  }

  @Test
  @DisplayName("[JOB-01] 끝나는 시간이 없는 일당 공고에 시급만 PATCH하면 400(endTime)이고 끝나는 시간과 함께 보내면 시급 공고가 된다")
  void dailyJobNeedsEndTimeToBecomeHourly() throws Exception {
    long id = job("OPEN");

    update(id, poster, "{\"hourlyWage\":12000}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.fieldErrors[0].field").value("endTime"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(JobInputRules.REQUIRED));

    update(id, poster, "{\"hourlyWage\":12000,\"endTime\":\"13:00\",\"restMinutes\":60}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.hourlyWage").value(12_000))
        .andExpect(jsonPath("$.restMinutes").value(60))
        .andExpect(jsonPath("$.dailyWage").value(48_000));
  }

  @Test
  @DisplayName("[JOB-01] 시작 시간을 저장된 끝나는 시간보다 늦게 PATCH하면 400 INVALID_INPUT(endTime)이다")
  void startTimeAfterStoredEndTime() throws Exception {
    long id = hourlyJob();

    update(id, poster, "{\"startTime\":\"13:30\"}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[0].field").value("endTime"))
        .andExpect(jsonPath("$.fieldErrors[0].message").value(JobInputRules.END_TIME_MESSAGE));
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "{\"dailyWage\":70000,\"hourlyWage\":12000}|dailyWage|일당과 시급 중 하나만 입력하세요.",
        "{\"dailyWage\":500,\"hourlyWage\":12000}|dailyWage|일당과 시급 중 하나만 입력하세요.",
        "{\"hourlyWage\":12005}|hourlyWage|시급은 5,000~100,000원 사이에서 10원 단위로 입력하세요.",
        "{\"hourlyWage\":null}|hourlyWage|필수 항목입니다. 값을 입력하거나 고르세요.",
        "{\"restMinutes\":15}|restMinutes|쉬는 시간은 0~240분 사이에서 10분 단위로 입력하세요.",
        "{\"restMinutes\":null}|restMinutes|필수 항목입니다. 값을 입력하거나 고르세요.",
        "{\"endTime\":null}|endTime|필수 항목입니다. 값을 입력하거나 고르세요."
      })
  @DisplayName("[JOB-01] 일당과 시급을 함께 보내거나 시급·쉬는 시간·끝나는 시간이 규칙에 맞지 않으면 PATCH는 400이고 그 field다")
  void invalidPayFields(String body, String field, String message) throws Exception {
    update(hourlyJob(), poster, body)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains(field)))
        .andExpect(jsonPath("$.fieldErrors[*].message").value(contains(message)));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"{\"hourlyWage\":12000}", "{\"endTime\":\"13:00\"}", "{\"restMinutes\":0}"})
  @DisplayName(
      "[JOB-01] (E-04) APPLIED 지원이 있는 공고에 hourlyWage, endTime, restMinutes를 PATCH하면 409 INVALID_STATE다")
  void payFieldsWithAppliedAreConflict(String body) throws Exception {
    long id = hourlyJob();
    ApplicationFixture.insert(jdbc, id, workerId, "APPLIED");

    update(id, poster, body)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));
  }

  private long hourlyJob() {
    long id = job("OPEN");
    jdbc.update(
        "UPDATE job_post SET start_time = '09:00', end_time = '13:00', hourly_wage = 12000,"
            + " daily_wage = 48000 WHERE id = ?",
        id);
    return id;
  }

  private ResultActions update(long id, MockHttpSession session, String body) throws Exception {
    return mockMvc.perform(
        withToken(patch("/api/jobs/{id}", id))
            .session(session)
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  private long job(String status) {
    return JobFixture.insert(jdbc, posterId, status, created(), List.of(today.plusDays(10)));
  }

  private LocalDateTime created() {
    return LocalDateTime.of(2031, 3, 1, 9, 0);
  }

  private String column(long id, String column) {
    return jdbc.queryForObject(
        "SELECT " + column + " FROM job_post WHERE id = ?", String.class, id);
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
}
