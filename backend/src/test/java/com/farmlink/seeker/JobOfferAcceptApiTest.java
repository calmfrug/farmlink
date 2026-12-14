package com.farmlink.seeker;

import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.JobOfferFixture;
import com.farmlink.support.WorkScheduleFixture;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class JobOfferAcceptApiTest extends JobOfferApiBase {

  private static final String DUPLICATE_MESSAGE = "이미 이 공고에 지원했어요. 지원을 취소한 뒤 제안을 수락해 주세요.";

  private final JsonMapper json = JsonMapper.builder().build();

  @Test
  @DisplayName(
      "[SEK-04] 남은 자리 2인 OPEN 공고의 OFFERED 제안을 수락하면 200 ACCEPTED, applicationId, ACCEPTED 지원, 모든 작업일 PENDING 근무(현장 확인 코드), accepted_count 1 증가, OFFER_ACCEPTED 알림이 생긴다")
  void acceptCreatesAcceptedApplicationAndSchedules() throws Exception {
    long job = jobWith(3, 1, List.of(TODAY.plusDays(5), TODAY.plusDays(6)));
    long offerId = JobOfferFixture.insert(jdbc, job, postId, posterId, workerId, "OFFERED");

    mockMvc
        .perform(acceptRequest(worker, offerId))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(offerId))
        .andExpect(jsonPath("$.status").value("ACCEPTED"))
        .andExpect(jsonPath("$.applicationId").isNumber())
        .andExpect(jsonPath("$.respondedAt").isNotEmpty());

    long applicationId = applicationIdOf(offerId);
    assertThat(
            jdbc.queryForObject(
                "SELECT status FROM job_application WHERE id = ? AND job_post_id = ?"
                    + " AND applicant_id = ?",
                String.class,
                applicationId,
                job,
                workerId))
        .isEqualTo("ACCEPTED");
    List<Map<String, Object>> schedules =
        jdbc.queryForList(
            "SELECT attendance, checkin_code FROM work_schedule WHERE application_id = ?",
            applicationId);
    assertThat(schedules).hasSize(2);
    assertThat(schedules)
        .allSatisfy(row -> {
          assertThat(row.get("attendance")).isEqualTo("PENDING");
          assertThat((String) row.get("checkin_code")).matches("\\d{6}");
        });
    assertThat(acceptedCount(job)).isEqualTo(2);
    assertThat(jobStatus(job)).isEqualTo("OPEN");
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM notification WHERE member_id = ? AND type = 'OFFER_ACCEPTED'"
                    + " AND application_id = ?",
                Integer.class,
                posterId,
                applicationId))
        .isEqualTo(1);
  }

  @Test
  @DisplayName("[SEK-04] 남은 자리가 1인 공고의 OFFERED 제안을 수락하면 공고가 CLOSED가 된다")
  void lastSlotClosesJob() throws Exception {
    long job = jobWith(3, 2, List.of(TODAY.plusDays(5)));
    long offerId = JobOfferFixture.insert(jdbc, job, postId, posterId, workerId, "OFFERED");

    mockMvc.perform(acceptRequest(worker, offerId)).andExpect(status().isOk());

    assertThat(acceptedCount(job)).isEqualTo(3);
    assertThat(jobStatus(job)).isEqualTo("CLOSED");
  }

  @Test
  @DisplayName(
      "[SEK-04] (D210, E-02) 정원이 차서 CLOSED인 공고의 제안은 409 HEADCOUNT_FULL이고 OFFERED로 남으며, 수락 하나가 취소돼 공고가 OPEN으로 돌아오면 수락이 200이다")
  void fullJobKeepsOfferUntilAcceptedApplicationIsCanceled() throws Exception {
    long job = jobWith(3, 3, List.of(TODAY.plusDays(5)));
    jdbc.update("UPDATE job_post SET status = 'CLOSED' WHERE id = ?", job);
    long accepted = ApplicationFixture.insert(jdbc, job, otherId, "ACCEPTED");
    WorkScheduleFixture.pending(jdbc, accepted, otherId, TODAY.plusDays(5));
    long offerId = JobOfferFixture.insert(jdbc, job, postId, posterId, workerId, "OFFERED");

    mockMvc
        .perform(acceptRequest(worker, offerId))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("HEADCOUNT_FULL"));
    assertThat(offerCount(job, "OFFERED")).isEqualTo(1);

    mockMvc
        .perform(withToken(post("/api/applications/{id}/cancel", accepted)).session(other))
        .andExpect(status().isOk());
    assertThat(jobStatus(job)).isEqualTo("OPEN");

    mockMvc.perform(acceptRequest(worker, offerId)).andExpect(status().isOk());
    assertThat(offerCount(job, "ACCEPTED")).isEqualTo(1);
  }

  @Test
  @DisplayName(
      "[SEK-04] 오늘이 첫 작업일인 공고, 날짜로 CLOSED인 공고, CANCELED 공고의 OFFERED 제안을 수락하면 409 INVALID_STATE다")
  void unacceptableJobIsInvalidState() throws Exception {
    long firstDayToday = jobWith(3, 0, List.of(TODAY));
    long closed = jobWith(3, 1, List.of(TODAY.minusDays(1)));
    jdbc.update("UPDATE job_post SET status = 'CLOSED' WHERE id = ?", closed);
    long canceled = jobWith(3, 0, List.of(TODAY.plusDays(5)));
    jdbc.update("UPDATE job_post SET status = 'CANCELED' WHERE id = ?", canceled);

    for (long job : List.of(firstDayToday, closed, canceled)) {
      long offerId = JobOfferFixture.insert(jdbc, job, postId, posterId, workerId, "OFFERED");
      mockMvc
          .perform(acceptRequest(worker, offerId))
          .andExpect(status().isConflict())
          .andExpect(jsonPath("$.code").value("INVALID_STATE"));
      assertThat(offerCount(job, "OFFERED")).isEqualTo(1);
    }
  }

  @Test
  @DisplayName(
      "[SEK-04] 제안을 받은 뒤 같은 공고에 지원(APPLIED)했으면 409 DUPLICATE와 판정 8의 문구, 그 지원이 REJECTED면 409 INVALID_STATE다")
  void existingApplicationBlocksAccept() throws Exception {
    long offerId = JobOfferFixture.insert(jdbc, jobId, postId, posterId, workerId, "OFFERED");
    ApplicationFixture.insert(jdbc, jobId, workerId, "APPLIED");
    long rejectedJob = jobWith(3, 0, List.of(TODAY.plusDays(5)));
    long rejectedOffer =
        JobOfferFixture.insert(jdbc, rejectedJob, postId, posterId, workerId, "OFFERED");
    ApplicationFixture.insert(jdbc, rejectedJob, workerId, "REJECTED");

    mockMvc
        .perform(acceptRequest(worker, offerId))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("DUPLICATE"))
        .andExpect(jsonPath("$.message").value(DUPLICATE_MESSAGE));
    mockMvc
        .perform(acceptRequest(worker, rejectedOffer))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));

    assertThat(offerCount(jobId, "OFFERED")).isEqualTo(1);
    assertThat(offerCount(rejectedJob, "OFFERED")).isEqualTo(1);
  }

  @Test
  @DisplayName("[SEK-04] (D212) 구인자나 제3자가 수락·거절하면 403 FORBIDDEN이고 없는 제안이면 404 NOT_FOUND다")
  void nonWorkerIsForbidden() throws Exception {
    long offerId = JobOfferFixture.insert(jdbc, jobId, postId, posterId, workerId, "OFFERED");

    for (var session : List.of(poster, other)) {
      mockMvc
          .perform(acceptRequest(session, offerId))
          .andExpect(status().isForbidden())
          .andExpect(jsonPath("$.code").value("FORBIDDEN"));
      mockMvc
          .perform(declineRequest(session, offerId))
          .andExpect(status().isForbidden())
          .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }
    mockMvc
        .perform(acceptRequest(worker, 987654321L))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    mockMvc
        .perform(declineRequest(worker, 987654321L))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    assertThat(offerCount(jobId, "OFFERED")).isEqualTo(1);
  }

  @Test
  @DisplayName("[SEK-04] DECLINED·CANCELED·ACCEPTED 제안을 수락하면 409 INVALID_STATE다")
  void closedOfferIsInvalidState() throws Exception {
    for (String state : List.of("DECLINED", "CANCELED", "ACCEPTED")) {
      long job = jobWith(3, 0, List.of(TODAY.plusDays(5)));
      Long applicationId =
          state.equals("ACCEPTED")
              ? ApplicationFixture.insert(jdbc, job, workerId, "ACCEPTED")
              : null;
      long offerId =
          JobOfferFixture.insert(
              jdbc,
              job,
              postId,
              posterId,
              workerId,
              state,
              java.time.LocalDateTime.of(2031, 3, 5, 9, 0),
              applicationId);

      mockMvc
          .perform(acceptRequest(worker, offerId))
          .andExpect(status().isConflict())
          .andExpect(jsonPath("$.code").value("INVALID_STATE"));
    }
  }

  @Test
  @DisplayName(
      "[SEK-04] OFFERED 제안을 구직자가 거절하면 200 DECLINED, respondedAt이 Clock 시각이고 구인자에게 OFFER_DECLINED 알림이 생긴다. 다시 거절하면 409 INVALID_STATE다")
  void declineMarksDeclinedAndNotifies() throws Exception {
    long offerId = JobOfferFixture.insert(jdbc, jobId, postId, posterId, workerId, "OFFERED");

    mockMvc
        .perform(declineRequest(worker, offerId))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("DECLINED"))
        .andExpect(jsonPath("$.respondedAt").value("2031-03-10T12:00:00+09:00"));

    assertThat(notificationCount(posterId, "OFFER_DECLINED")).isEqualTo(1);
    mockMvc
        .perform(declineRequest(worker, offerId))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));
    assertThat(notificationCount(posterId, "OFFER_DECLINED")).isEqualTo(1);
  }

  @Test
  @DisplayName("[SEK-04] 제안 수락으로 만든 지원은 지원 수락으로 만든 지원과 같은 필드로 조회되고 E-17 조건대로 서로의 phone이 보인다")
  void offerApplicationReadsLikeAcceptedApplication() throws Exception {
    jdbc.update("UPDATE member SET phone = '010-1111-2222' WHERE id = ?", posterId);
    jdbc.update("UPDATE member SET phone = '010-3333-4444' WHERE id = ?", workerId);
    long offerId = JobOfferFixture.insert(jdbc, jobId, postId, posterId, workerId, "OFFERED");
    mockMvc.perform(acceptRequest(worker, offerId)).andExpect(status().isOk());
    long otherJob = jobWith(3, 0, List.of(TODAY.plusDays(8)));
    long applied = ApplicationFixture.insert(jdbc, otherJob, workerId, "APPLIED");
    mockMvc
        .perform(withToken(post("/api/applications/{id}/accept", applied)).session(poster))
        .andExpect(status().isOk());

    JsonNode mine = body(get("/api/applications/mine?size=20"), worker).get("content");
    JsonNode viaOffer = byJob(mine, jobId);
    JsonNode viaApply = byJob(mine, otherJob);
    assertThat(fieldNames(viaOffer)).isEqualTo(fieldNames(viaApply));
    assertThat(fieldNames(viaOffer.get("poster"))).isEqualTo(fieldNames(viaApply.get("poster")));
    assertThat(viaOffer.get("poster").get("phone").asText()).isEqualTo("010-1111-2222");

    JsonNode applicants =
        body(get("/api/jobs/{id}/applications", jobId), poster).get("content").get(0);
    assertThat(applicants.get("applicant").get("phone").asText()).isEqualTo("010-3333-4444");
  }

  @Test
  @DisplayName("[SEK-04] 제안 수락으로 만든 지원의 모든 날을 ATTENDED 처리하면 COMPLETED가 되고 정산이 생긴다")
  void attendanceCompletesOfferApplication() throws Exception {
    long offerId = JobOfferFixture.insert(jdbc, jobId, postId, posterId, workerId, "OFFERED");
    mockMvc.perform(acceptRequest(worker, offerId)).andExpect(status().isOk());
    long applicationId = applicationIdOf(offerId);
    long scheduleId =
        jdbc.queryForObject(
            "SELECT id FROM work_schedule WHERE application_id = ?", Long.class, applicationId);
    doReturn(Instant.parse("2031-03-15T03:00:00Z")).when(clock).instant();

    mockMvc
        .perform(
            withToken(patch("/api/schedules/{id}/attendance", scheduleId))
                .session(poster)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"attendance\":\"ATTENDED\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.applicationStatus").value("COMPLETED"));

    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM settlement WHERE application_id = ?",
                Integer.class,
                applicationId))
        .isEqualTo(1);
  }

  @Test
  @DisplayName("[NOT-02] 수락·거절 알림의 문구는 SCREENS 5절 문구에 공고 제목을 넣은 것이다")
  void notificationMessagesUseScreenText() throws Exception {
    long acceptedOffer = JobOfferFixture.insert(jdbc, jobId, postId, posterId, workerId, "OFFERED");
    long otherJob = jobWith(3, 0, List.of(TODAY.plusDays(8)));
    long declinedOffer =
        JobOfferFixture.insert(jdbc, otherJob, postId, posterId, workerId, "OFFERED");

    mockMvc.perform(acceptRequest(worker, acceptedOffer)).andExpect(status().isOk());
    mockMvc.perform(declineRequest(worker, declinedOffer)).andExpect(status().isOk());

    List<Map<String, Object>> rows =
        jdbc.queryForList(
            "SELECT type, message FROM notification WHERE member_id = ? ORDER BY id", posterId);
    assertThat(rows)
        .extracting(row -> row.get("type"), row -> row.get("message"))
        .containsExactly(
            org.assertj.core.groups.Tuple.tuple(
                "OFFER_ACCEPTED", "\"사과 수확 일손\" 공고로 보낸 제안을 구직자가 수락했어요. 근무가 확정됐어요."),
            org.assertj.core.groups.Tuple.tuple(
                "OFFER_DECLINED", "\"사과 수확 일손\" 공고로 보낸 제안을 구직자가 거절했어요."));
  }

  @Test
  @DisplayName(
      "[SEK-04] 2일을 제안한 OFFERED 제안을 수락하면 지원 ACCEPTED의 workDates가 그 2일이고 근무 2행이며 그 2일의 수락 인원만 1씩 늘고 구인자에게 OFFER_ACCEPTED 알림이 생긴다")
  void acceptUsesOfferedDatesOnly() throws Exception {
    List<LocalDate> dates = List.of(TODAY.plusDays(5), TODAY.plusDays(6), TODAY.plusDays(7));
    long job = jobWith(3, 0, dates);
    long offerId =
        JobOfferFixture.insert(
            jdbc, job, postId, posterId, workerId, "OFFERED", List.of(dates.get(0), dates.get(2)));

    mockMvc
        .perform(acceptRequest(worker, offerId))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath("$.workDates")
                .value(contains(dates.get(0).toString(), dates.get(2).toString())));

    long applicationId = applicationIdOf(offerId);
    assertThat(
            jdbc.queryForList(
                "SELECT work_date FROM job_application_date WHERE application_id = ? ORDER BY"
                    + " work_date",
                String.class,
                applicationId))
        .containsExactly(dates.get(0).toString(), dates.get(2).toString());
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM work_schedule WHERE application_id = ?",
                Integer.class,
                applicationId))
        .isEqualTo(2);
    assertThat(
            jdbc.queryForList(
                "SELECT accepted_count FROM job_post_date WHERE job_post_id = ? ORDER BY"
                    + " work_date",
                Integer.class,
                job))
        .containsExactly(1, 0, 1);
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM notification WHERE member_id = ? AND type = 'OFFER_ACCEPTED'"
                    + " AND application_id = ?",
                Integer.class,
                posterId,
                applicationId))
        .isEqualTo(1);
  }

  @Test
  @DisplayName("[SEK-04] 제안한 날짜 중 하나가 그사이 가득 차면 409 HEADCOUNT_FULL이고 제안은 OFFERED이며 지원·근무가 생기지 않는다")
  void offeredDateFilledMeanwhile() throws Exception {
    List<LocalDate> dates = List.of(TODAY.plusDays(5), TODAY.plusDays(6));
    long job = jobWith(3, 0, dates);
    long offerId = JobOfferFixture.insert(jdbc, job, postId, posterId, workerId, "OFFERED", dates);
    jdbc.update(
        "UPDATE job_post_date SET accepted_count = 3 WHERE job_post_id = ? AND work_date = ?",
        job,
        dates.get(1));

    mockMvc
        .perform(acceptRequest(worker, offerId))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("HEADCOUNT_FULL"));

    assertThat(
            jdbc.queryForObject("SELECT status FROM job_offer WHERE id = ?", String.class, offerId))
        .isEqualTo("OFFERED");
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM job_application WHERE job_post_id = ?", Integer.class, job))
        .isZero();
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM work_schedule", Integer.class)).isZero();
  }

  @Test
  @DisplayName(
      "[SEK-04] 제안한 날짜가 구직자의 다른 수락 근무와 겹치면 409 SCHEDULE_CONFLICT이고 수락 인원이 그대로이며 제안은 OFFERED다")
  void offeredDateConflictsWithOtherSchedule() throws Exception {
    List<LocalDate> dates = List.of(TODAY.plusDays(5), TODAY.plusDays(6));
    long job = jobWith(3, 0, dates);
    long otherJob = jobWith(3, 1, List.of(dates.get(1)));
    long accepted = ApplicationFixture.insert(jdbc, otherJob, workerId, "ACCEPTED");
    WorkScheduleFixture.pending(jdbc, accepted, workerId, dates.get(1));
    long offerId = JobOfferFixture.insert(jdbc, job, postId, posterId, workerId, "OFFERED", dates);

    mockMvc
        .perform(acceptRequest(worker, offerId))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("SCHEDULE_CONFLICT"));

    assertThat(acceptedCount(job)).isZero();
    assertThat(
            jdbc.queryForObject("SELECT status FROM job_offer WHERE id = ?", String.class, offerId))
        .isEqualTo("OFFERED");
  }

  @Test
  @DisplayName("[SEK-04] 받은 제안 목록에서 제안한 날짜가 모두 열린 제안은 acceptable이 true, 하나가 가득 찬 제안은 false다")
  void acceptableFollowsOfferedDates() throws Exception {
    List<LocalDate> dates = List.of(TODAY.plusDays(5), TODAY.plusDays(6));
    long openJob = jobWith(3, 0, dates);
    long fullDateJob = jobWith(3, 0, dates);
    jdbc.update(
        "UPDATE job_post_date SET accepted_count = 3 WHERE job_post_id = ? AND work_date = ?",
        fullDateJob,
        dates.get(1));
    long openOffer =
        JobOfferFixture.insert(
            jdbc, openJob, postId, posterId, workerId, "OFFERED", List.of(dates.get(0)));
    long fullOffer =
        JobOfferFixture.insert(jdbc, fullDateJob, postId, posterId, workerId, "OFFERED", dates);

    mockMvc
        .perform(get("/api/offers/received").session(worker))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath("$.content[?(@.id==%d)].acceptable".formatted(openOffer))
                .value(contains(true)))
        .andExpect(
            jsonPath("$.content[?(@.id==%d)].acceptable".formatted(fullOffer))
                .value(contains(false)));
  }

  private long jobWith(int headcount, int accepted, List<LocalDate> dates) {
    long job = JobFixture.insert(jdbc, posterId, "OPEN", CREATED_AT, dates);
    jdbc.update("UPDATE job_post SET headcount = ? WHERE id = ?", headcount, job);
    jdbc.update("UPDATE job_post_date SET accepted_count = ? WHERE job_post_id = ?", accepted, job);
    return job;
  }

  private long applicationIdOf(long offerId) {
    return jdbc.queryForObject(
        "SELECT application_id FROM job_offer WHERE id = ?", Long.class, offerId);
  }

  private int acceptedCount(long job) {
    return jdbc.queryForObject(
        "SELECT MAX(accepted_count) FROM job_post_date WHERE job_post_id = ?", Integer.class, job);
  }

  private String jobStatus(long job) {
    return jdbc.queryForObject("SELECT status FROM job_post WHERE id = ?", String.class, job);
  }

  private JsonNode body(
      org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request,
      org.springframework.mock.web.MockHttpSession session)
      throws Exception {
    String content =
        mockMvc
            .perform(withToken(request).session(session))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    return json.readTree(content);
  }

  private static JsonNode byJob(JsonNode content, long jobPostId) {
    for (JsonNode item : content) {
      if (item.get("job").get("id").asLong() == jobPostId) {
        return item;
      }
    }
    throw new AssertionError("지원이 없다: " + jobPostId);
  }

  private static List<String> fieldNames(JsonNode node) {
    return node.propertyNames().stream().sorted().toList();
  }
}
