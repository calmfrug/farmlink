package com.farmlink.seeker;

import static com.farmlink.job.dto.JobInputRules.REQUIRED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.ApplicationFixture;
import com.farmlink.support.BlockFixture;
import com.farmlink.support.JobFixture;
import com.farmlink.support.JobOfferFixture;
import com.farmlink.support.SeekerPostFixture;
import com.farmlink.support.StatsFixture;
import com.jayway.jsonpath.JsonPath;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class FavoriteWorkerApiTest extends FavoriteWorkerApiBase {

  private static final String SELF = "나는 담을 수 없어요.";
  private static final String NOT_ACTIVE = "지금은 담을 수 없는 작업자예요.";
  private static final String NO_COMPLETED = "함께 일을 마친 작업자만 담을 수 있어요.";
  private static final String BLOCKED = "차단 관계인 회원은 담을 수 없어요.";
  private static final String DUPLICATE = "이미 담은 작업자예요.";

  @Test
  @DisplayName("[SEK-06] 내 공고에서 COMPLETED 지원이 있는 ACTIVE 작업자를 담으면 201이고 목록에 함께 일한 횟수와 마지막 날과 함께 나온다")
  void addCompletedWorkerAndListWithTogetherCountAndLastWorkedOn() throws Exception {
    completedApplication(posterId, workerId, LocalDateTime.of(2031, 3, 5, 10, 0));
    completedApplication(posterId, workerId, LocalDateTime.of(2031, 3, 8, 18, 0));

    mockMvc
        .perform(addRequest(workerId))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.worker.id").value(workerId))
        .andExpect(jsonPath("$.workerStatus").value("ACTIVE"))
        .andExpect(jsonPath("$.offerable").value(true))
        .andExpect(jsonPath("$.togetherCount").value(2))
        .andExpect(jsonPath("$.lastWorkedOn").value("2031-03-08"))
        .andExpect(jsonPath("$.favoritedAt").isNotEmpty());

    mockMvc
        .perform(listRequest(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content", hasSize(1)))
        .andExpect(jsonPath("$.content[0].worker.id").value(workerId))
        .andExpect(jsonPath("$.content[0].togetherCount").value(2))
        .andExpect(jsonPath("$.content[0].lastWorkedOn").value("2031-03-08"));
    assertThat(favoriteCount(posterId, workerId)).isEqualTo(1);
  }

  @Test
  @DisplayName("[SEK-06] 작업자의 지원이 NO_SHOW·취소·진행 중·수락됨뿐이면 담기는 409 INVALID_STATE이고 행을 만들지 않는다")
  void nonCompletedApplicationsAreInvalidState() throws Exception {
    for (String status : List.of("NO_SHOW", "CANCELED", "APPLIED", "ACCEPTED")) {
      long jobId =
          JobFixture.insert(jdbc, posterId, "OPEN", CREATED_AT, List.of(TODAY.plusDays(5)));
      ApplicationFixture.insert(jdbc, jobId, workerId, status);
    }

    mockMvc
        .perform(addRequest(workerId))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"))
        .andExpect(jsonPath("$.message").value(NO_COMPLETED));
    assertThat(favoriteCount(posterId)).isZero();
  }

  @Test
  @DisplayName("[SEK-06] 다른 구인자의 공고에서만 COMPLETED로 일한 작업자는 담을 수 없고 409 INVALID_STATE다")
  void completedOnlyOnOthersJobIsInvalidState() throws Exception {
    completedApplication(otherId, workerId, FINISHED_AT);

    mockMvc
        .perform(addRequest(workerId))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"))
        .andExpect(jsonPath("$.message").value(NO_COMPLETED));
    assertThat(favoriteCount(posterId)).isZero();
  }

  @Test
  @DisplayName("[SEK-06] 본인을 담으면 409 INVALID_STATE이고 message가 안내 문구이며 행을 만들지 않는다")
  void addSelfIsInvalidState() throws Exception {
    mockMvc
        .perform(addRequest(posterId))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"))
        .andExpect(jsonPath("$.message").value(SELF));
    assertThat(favoriteCount(posterId, posterId)).isZero();
  }

  @Test
  @DisplayName("[SEK-06] 정지·탈퇴한 작업자를 담으면 409 INVALID_STATE이고 message가 안내 문구이며 행을 만들지 않는다")
  void addNonActiveWorkerIsInvalidState() throws Exception {
    jdbc.update("UPDATE member SET status = 'SUSPENDED' WHERE id = ?", workerId);
    jdbc.update("UPDATE member SET status = 'WITHDRAWN', name = '탈퇴회원' WHERE id = ?", otherId);

    mockMvc
        .perform(addRequest(workerId))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"))
        .andExpect(jsonPath("$.message").value(NOT_ACTIVE));
    mockMvc
        .perform(addRequest(otherId))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"))
        .andExpect(jsonPath("$.message").value(NOT_ACTIVE));
    assertThat(favoriteCount(posterId)).isZero();
  }

  @Test
  @DisplayName("[SEK-06] 관리자 회원이나 없는 회원을 담으면 404 NOT_FOUND이고 행을 만들지 않는다")
  void addAdminOrMissingWorkerIsNotFound() throws Exception {
    mockMvc
        .perform(addRequest(adminId))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    mockMvc
        .perform(addRequest(987654321L))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    assertThat(favoriteCount(posterId)).isZero();
  }

  @Test
  @DisplayName("[SEK-06] 활성 차단이 있는 작업자를 담으면 409 BLOCKED이고 message가 안내 문구이며 행을 만들지 않는다")
  void addBlockedWorkerIsBlocked() throws Exception {
    completedApplication(posterId, workerId, FINISHED_AT);
    BlockFixture.active(jdbc, posterId, workerId, adminId);

    mockMvc
        .perform(addRequest(workerId))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("BLOCKED"))
        .andExpect(jsonPath("$.message").value(BLOCKED));
    assertThat(favoriteCount(posterId)).isZero();
  }

  @Test
  @DisplayName("[SEK-06] 이미 담은 작업자를 다시 담으면 409 DUPLICATE이고 message가 안내 문구이며 행은 하나다")
  void addDuplicateIsDuplicate() throws Exception {
    completedApplication(posterId, workerId, FINISHED_AT);
    mockMvc.perform(addRequest(workerId)).andExpect(status().isCreated());

    mockMvc
        .perform(addRequest(workerId))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("DUPLICATE"))
        .andExpect(jsonPath("$.message").value(DUPLICATE));
    assertThat(favoriteCount(posterId, workerId)).isEqualTo(1);
  }

  @Test
  @DisplayName("[SEK-06] 첫 쪽이 가득 차면 담은 작업자 건수는 구인자 조건을 적용하고 차단한 작업자를 뺀 수다")
  void listCountAppliesPosterAndExcludesBlocked() throws Exception {
    long secondWorker = member("fw-second@farm.com", "USER", "ACTIVE");
    long blockedWorker = member("fw-blocked@farm.com", "USER", "ACTIVE");
    favorite(posterId, workerId, CREATED_AT);
    favorite(posterId, secondWorker, CREATED_AT.plusMinutes(1));
    favorite(otherId, workerId, CREATED_AT.plusMinutes(2));
    favorite(posterId, blockedWorker, CREATED_AT.plusMinutes(3));
    BlockFixture.active(jdbc, posterId, blockedWorker, adminId, LocalDateTime.of(2031, 3, 9, 9, 0));

    mockMvc
        .perform(listRequest(poster).param("size", "1"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.totalElements").value(2));
  }

  @Test
  @DisplayName("[SEK-06] 담은 작업자를 빼면 204이고 내 목록에서 사라지며 다른 구인자의 목록은 그대로다")
  void removeDeletesOwnRowAndKeepsOtherList() throws Exception {
    favorite(posterId, workerId, CREATED_AT);
    favorite(otherId, workerId, CREATED_AT.plusHours(1));

    mockMvc.perform(deleteRequest(poster, workerId)).andExpect(status().isNoContent());

    mockMvc
        .perform(listRequest(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(0))
        .andExpect(jsonPath("$.content", hasSize(0)));
    mockMvc
        .perform(listRequest(other))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[0].worker.id").value(workerId));
    assertThat(favoriteCount(posterId, workerId)).isZero();
    assertThat(favoriteCount(otherId, workerId)).isEqualTo(1);
  }

  @Test
  @DisplayName("[SEK-06] 담지 않은 작업자를 빼면 404 NOT_FOUND이고 다른 구인자의 목록은 그대로다")
  void removeUnfavoritedIsNotFound() throws Exception {
    favorite(otherId, workerId, CREATED_AT);

    mockMvc
        .perform(deleteRequest(poster, workerId))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    assertThat(favoriteCount(otherId, workerId)).isEqualTo(1);
  }

  @Test
  @DisplayName("[SEK-06] 목록은 담은 최신순이고 한 줄의 등급·평균 평점·완료 건수·노쇼 90일이 회원 프로필과 같다")
  void listOrdersNewestFirstAndMatchesProfileMetrics() throws Exception {
    long thirdWorker = member("fw-third@farm.com", "USER", "ACTIVE");
    favorite(posterId, workerId, LocalDateTime.of(2031, 3, 1, 10, 0));
    favorite(posterId, otherId, LocalDateTime.of(2031, 3, 1, 12, 0));
    favorite(posterId, thirdWorker, LocalDateTime.of(2031, 3, 1, 11, 0));
    completedApplication(posterId, workerId, FINISHED_AT);
    StatsFixture.reviewOfWorker(jdbc, posterId, workerId, 4, LocalDateTime.of(2031, 3, 5, 9, 0));
    StatsFixture.reviewOfWorker(jdbc, posterId, workerId, 5, LocalDateTime.of(2031, 3, 6, 9, 0));
    StatsFixture.noShowOn(jdbc, posterId, workerId, TODAY.minusDays(10));
    StatsFixture.reviewOfWorker(jdbc, posterId, otherId, 3, LocalDateTime.of(2031, 3, 5, 9, 0));
    long completedJob =
        StatsFixture.completedJob(jdbc, otherId, LocalDateTime.of(2031, 3, 6, 12, 0));
    ApplicationFixture.insertFinished(jdbc, completedJob, workerId, "COMPLETED", FINISHED_AT);

    String listBody =
        mockMvc
            .perform(listRequest(poster))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(3))
            .andExpect(jsonPath("$.content", hasSize(3)))
            .andReturn()
            .getResponse()
            .getContentAsString();
    List<Long> expectedOrder = List.of(otherId, thirdWorker, workerId);
    for (int i = 0; i < expectedOrder.size(); i++) {
      long id = expectedOrder.get(i);
      String profileBody =
          mockMvc
              .perform(get("/api/members/{id}/profile", id).session(other))
              .andExpect(status().isOk())
              .andReturn()
              .getResponse()
              .getContentAsString();
      assertThat(JsonPath.parse(listBody).read("$.content[%d].worker.id".formatted(i), Long.class))
          .isEqualTo(id);
      String listedName =
          JsonPath.parse(listBody).read("$.content[%d].worker.name".formatted(i), String.class);
      assertThat(listedName).isEqualTo("김농부");
      assertThat(JsonPath.parse(profileBody).read("$.name", String.class)).isEqualTo("김*부");
      for (String field : List.of("gradeCode", "avgRating", "completedCount", "noShowCount90d")) {
        Object listed =
            JsonPath.parse(listBody).read("$.content[%d].worker.%s".formatted(i, field));
        Object profiled = JsonPath.parse(profileBody).read("$." + field);
        assertThat(listed).as("worker %d %s", id, field).isEqualTo(profiled);
      }
    }
  }

  @Test
  @DisplayName("[SEK-06] 활성 차단이 있는 작업자는 목록에서 빠지고 totalElements도 줄며 차단을 풀면 다시 나온다")
  void listExcludesBlockedThenShowsAfterRelease() throws Exception {
    favorite(posterId, workerId, LocalDateTime.of(2031, 3, 1, 11, 0));
    favorite(posterId, otherId, LocalDateTime.of(2031, 3, 1, 12, 0));
    long blockId = BlockFixture.active(jdbc, posterId, workerId, adminId);

    mockMvc
        .perform(listRequest(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content", hasSize(1)))
        .andExpect(jsonPath("$.content[0].worker.id").value(otherId));

    jdbc.update(
        "UPDATE member_block SET released_at = ?, released_by = ?, release_reason = ? WHERE id = ?",
        LocalDateTime.of(2031, 3, 10, 11, 0),
        adminId,
        "오해가 풀렸습니다.",
        blockId);
    sqlSession.clearCache();

    mockMvc
        .perform(listRequest(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(2))
        .andExpect(jsonPath("$.content", hasSize(2)))
        .andExpect(jsonPath("$.content[0].worker.id").value(otherId))
        .andExpect(jsonPath("$.content[1].worker.id").value(workerId));
  }

  @Test
  @DisplayName(
      "[SEK-06] 담은 뒤 정지·탈퇴한 작업자는 목록에 SUSPENDED·WITHDRAWN과 탈퇴회원 이름으로 나오고 offerable이 false이며 정지를 풀면 ACTIVE다")
  void listShowsSuspendedAndWithdrawnWorkers() throws Exception {
    favorite(posterId, workerId, LocalDateTime.of(2031, 3, 1, 11, 0));
    favorite(posterId, otherId, LocalDateTime.of(2031, 3, 1, 12, 0));
    jdbc.update("UPDATE member SET status = 'SUSPENDED' WHERE id = ?", workerId);
    jdbc.update("UPDATE member SET status = 'WITHDRAWN', name = '탈퇴회원' WHERE id = ?", otherId);

    mockMvc
        .perform(listRequest(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].worker.id").value(otherId))
        .andExpect(jsonPath("$.content[0].worker.name").value("탈퇴회원"))
        .andExpect(jsonPath("$.content[0].workerStatus").value("WITHDRAWN"))
        .andExpect(jsonPath("$.content[0].offerable").value(false))
        .andExpect(jsonPath("$.content[1].worker.id").value(workerId))
        .andExpect(jsonPath("$.content[1].workerStatus").value("SUSPENDED"))
        .andExpect(jsonPath("$.content[1].offerable").value(false));

    jdbc.update("UPDATE member SET status = 'ACTIVE' WHERE id = ?", workerId);
    sqlSession.clearCache();

    mockMvc
        .perform(listRequest(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[1].worker.id").value(workerId))
        .andExpect(jsonPath("$.content[1].workerStatus").value("ACTIVE"))
        .andExpect(jsonPath("$.content[1].offerable").value(true));
  }

  @Test
  @DisplayName("[SEK-06] 구인자가 담은 작업자의 받은 제안·내 정보·알림 목록 응답에는 담겼다는 값이 없고 알림이 생기지 않는다")
  void favoritingIsInvisibleToWorkerAndCreatesNoNotification() throws Exception {
    completedApplication(posterId, workerId, FINISHED_AT);
    long offerJobId =
        JobFixture.insert(jdbc, posterId, "OPEN", CREATED_AT, List.of(TODAY.plusDays(5)));
    long seekerPostId =
        SeekerPostFixture.insert(jdbc, workerId, "OPEN", CREATED_AT, List.of(TODAY.plusDays(3)));
    long offerId =
        JobOfferFixture.insert(jdbc, offerJobId, seekerPostId, posterId, workerId, "OFFERED");
    mockMvc.perform(addRequest(workerId)).andExpect(status().isCreated());

    String meBody =
        mockMvc
            .perform(get("/api/members/me").session(worker))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    String offersBody =
        mockMvc
            .perform(get("/api/offers/received").session(worker))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content", hasSize(1)))
            .andExpect(jsonPath("$.content[0].id").value(offerId))
            .andReturn()
            .getResponse()
            .getContentAsString();
    String notificationsBody =
        mockMvc
            .perform(get("/api/notifications").session(worker))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();

    assertThat(meBody).contains("\"id\"");
    assertThat(meBody.toLowerCase()).doesNotContain("favorit");
    assertThat(offersBody).contains("\"content\"");
    assertThat(offersBody.toLowerCase()).doesNotContain("favorit");
    assertThat(notificationsBody).contains("\"content\"");
    assertThat(notificationsBody.toLowerCase()).doesNotContain("favorit");
    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM notification WHERE member_id = ?", Integer.class, workerId))
        .isZero();
  }

  @Test
  @DisplayName(
      "[SEK-06] 담지 않은 작업자의 상태는 담을 수 있으면 eligible true이고, 담은 작업자는 favorited true이며 담을 수 없으면 eligible false다")
  void stateReportsFavoritedAndEligible() throws Exception {
    completedApplication(posterId, workerId, FINISHED_AT);

    mockMvc
        .perform(stateRequest(poster, workerId))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.eligible").value(true))
        .andExpect(jsonPath("$.favorited").value(false));

    favorite(posterId, workerId, CREATED_AT);
    sqlSession.clearCache();

    mockMvc
        .perform(stateRequest(poster, workerId))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.favorited").value(true));

    mockMvc
        .perform(stateRequest(poster, otherId))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.eligible").value(false))
        .andExpect(jsonPath("$.favorited").value(false));
  }

  @Test
  @DisplayName("[SEK-06] 함께 일을 마쳤어도 정지됐거나 활성 차단이 있는 작업자와 본인의 상태는 eligible false다")
  void stateIsNotEligibleForSuspendedBlockedOrSelf() throws Exception {
    completedApplication(posterId, workerId, FINISHED_AT);
    completedApplication(posterId, otherId, FINISHED_AT);
    completedApplication(posterId, posterId, FINISHED_AT);
    jdbc.update("UPDATE member SET status = 'SUSPENDED' WHERE id = ?", workerId);
    BlockFixture.active(jdbc, posterId, otherId, adminId);

    for (long id : List.of(workerId, otherId, posterId)) {
      mockMvc
          .perform(stateRequest(poster, id))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.eligible").value(false))
          .andExpect(jsonPath("$.favorited").value(false));
    }
  }

  @Test
  @DisplayName("[SEK-06] 없는 회원이나 관리자 회원의 상태 확인은 404 NOT_FOUND다")
  void stateNotFoundForAdminOrMissingMember() throws Exception {
    mockMvc
        .perform(stateRequest(poster, adminId))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    mockMvc
        .perform(stateRequest(poster, 987654321L))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName("[SEK-06] 담기 요청에 workerId가 없으면 400 INVALID_INPUT(field workerId) 하나다")
  void addRequiresWorkerId() throws Exception {
    mockMvc
        .perform(addRequest(poster, "{}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
        .andExpect(jsonPath("$.fieldErrors", hasSize(1)))
        .andExpect(jsonPath("$.fieldErrors[*].field").value(contains("workerId")))
        .andExpect(jsonPath("$.fieldErrors[*].message").value(contains(REQUIRED)));
    assertThat(favoriteCount(posterId)).isZero();
  }

  @Test
  @DisplayName("[SEK-06] 관리자가 다시 부르기 목록·상태·담기·빼기를 호출하면 403 FORBIDDEN이다")
  void adminIsForbidden() throws Exception {
    mockMvc
        .perform(addRequest(admin, addBody(workerId)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    mockMvc
        .perform(listRequest(admin))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    mockMvc
        .perform(stateRequest(admin, workerId))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    mockMvc
        .perform(deleteRequest(admin, workerId))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
  }
}
