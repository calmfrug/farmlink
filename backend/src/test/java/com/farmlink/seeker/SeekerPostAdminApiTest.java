package com.farmlink.seeker;

import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.support.JobOfferFixture;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SeekerPostFixture;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.ResultActions;

class SeekerPostAdminApiTest extends JobOfferApiBase {

  private static final String REASON = "부적절한 소개 문구가 있어요.";

  @Test
  @DisplayName(
      "[SEK-05] OPEN 구직 글을 관리자가 reason과 함께 내리면 200 HIDDEN이고 hiddenReason, hiddenAt, hidden_by가 남는다")
  void hidesOpenPost() throws Exception {
    hide(postId, admin, body(REASON))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(postId))
        .andExpect(jsonPath("$.status").value("HIDDEN"))
        .andExpect(jsonPath("$.hiddenReason").value(REASON))
        .andExpect(jsonPath("$.hiddenAt").value("2031-03-10T12:00:00+09:00"));

    Map<String, Object> row = jdbc.queryForMap("SELECT * FROM seeker_post WHERE id = ?", postId);
    assertThat(row.get("status")).isEqualTo("HIDDEN");
    assertThat(row.get("hidden_reason")).isEqualTo(REASON);
    assertThat(row.get("hidden_at")).isEqualTo(LocalDateTime.of(2031, 3, 10, 12, 0));
    assertThat(row.get("hidden_by")).isEqualTo(adminId);
  }

  @Test
  @DisplayName(
      "[SEK-05] 구직 글을 내리면 작성자에게 SEEKER_POST_HIDDEN 알림이 한 건 생기고 문구에 구직 글 제목이 들어가며 jobPostId는 null이다")
  void hideNotifiesAuthor() throws Exception {
    String title =
        jdbc.queryForObject("SELECT title FROM seeker_post WHERE id = ?", String.class, postId);

    hide(postId, admin, body(REASON)).andExpect(status().isOk());

    assertThat(
            jdbc.queryForList(
                "SELECT member_id, job_post_id, message FROM notification WHERE type = ?",
                "SEEKER_POST_HIDDEN"))
        .singleElement()
        .satisfies(row -> {
          assertThat(row.get("member_id")).isEqualTo(workerId);
          assertThat(row.get("job_post_id")).isNull();
          assertThat(row.get("message"))
              .isEqualTo("\"" + title + "\" 구직 글을 관리자가 내렸어요. 내 구직 글에서 사유를 확인해 주세요.");
        });
  }

  @Test
  @DisplayName("[SEK-05] 내린 글은 다른 회원의 검색에 없고 상세는 404 NOT_FOUND다")
  void hiddenPostIsGoneForOthers() throws Exception {
    hide(postId, admin, body(REASON)).andExpect(status().isOk());

    mockMvc
        .perform(get("/api/seeker-posts").session(other))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id").value(not(hasItem((int) postId))));
    mockMvc
        .perform(get("/api/seeker-posts/{id}", postId).session(other))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName("[SEK-05] 내린 글의 작성자는 내 구직 글 목록에서 HIDDEN을 보고 상세에서 hiddenReason을 본다")
  void authorSeesHiddenReason() throws Exception {
    hide(postId, admin, body(REASON)).andExpect(status().isOk());

    mockMvc
        .perform(get("/api/seeker-posts/mine").param("status", "HIDDEN").session(worker))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[*].id").value(contains((int) postId)))
        .andExpect(jsonPath("$.content[0].status").value("HIDDEN"))
        .andExpect(jsonPath("$.content[0].hiddenReason").value(REASON));
    mockMvc
        .perform(get("/api/admin/seeker-posts").param("status", "HIDDEN").session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].hiddenReason").value(REASON));
    mockMvc
        .perform(get("/api/seeker-posts/{id}", postId).session(worker))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.hiddenReason").value(REASON))
        .andExpect(jsonPath("$.mine").value(true));
  }

  @Test
  @DisplayName("[SEK-05] CLOSED 글을 내리면 200 HIDDEN이고 HIDDEN 글을 다시 내리면 409 INVALID_STATE다")
  void hidesClosedButNotHidden() throws Exception {
    long closedId =
        SeekerPostFixture.insert(jdbc, otherId, "CLOSED", CREATED_AT, List.of(TODAY.plusDays(2)));

    hide(closedId, admin, body(REASON))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("HIDDEN"));
    hide(closedId, admin, body("다른 사유예요"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));

    assertThat(reasonOf(closedId)).isEqualTo(REASON);
  }

  @Test
  @DisplayName("[SEK-05] reason이 1자, 공백만, 없음이면 400 INVALID_INPUT이고 field reason 하나뿐이다")
  void rejectsInvalidReason() throws Exception {
    Map<String, String> messages =
        Map.of(
            body("가"),
            "사유는 2~500자로 입력하세요.",
            body("     "),
            "필수 항목입니다. 값을 입력하거나 고르세요.",
            "{}",
            "필수 항목입니다. 값을 입력하거나 고르세요.");
    for (Map.Entry<String, String> invalid : messages.entrySet()) {
      hide(postId, admin, invalid.getKey())
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
          .andExpect(jsonPath("$.fieldErrors.length()").value(1))
          .andExpect(jsonPath("$.fieldErrors[0].field").value("reason"))
          .andExpect(jsonPath("$.fieldErrors[0].message").value(invalid.getValue()));
    }

    assertThat(statusOf(postId)).isEqualTo("OPEN");
  }

  @Test
  @DisplayName("[SEK-05] 없는 id를 내리면 404 NOT_FOUND다")
  void hideUnknownPost() throws Exception {
    hide(999999L, admin, body(REASON))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName("[SEK-05] 첫 쪽이 가득 차면 관리자 구직 글 건수는 status와 keyword 조건을 함께 적용한 수다")
  void adminListCountAppliesStatusAndKeyword() throws Exception {
    long first =
        SeekerPostFixture.insert(
            jdbc, workerId, "CLOSED", CREATED_AT.plusHours(1), List.of(TODAY.plusDays(2)));
    long second =
        SeekerPostFixture.insert(
            jdbc, workerId, "CLOSED", CREATED_AT.plusHours(2), List.of(TODAY.plusDays(2)));
    long wrongStatus =
        SeekerPostFixture.insert(
            jdbc, otherId, "OPEN", CREATED_AT.plusHours(3), List.of(TODAY.plusDays(2)));
    long otherTitle =
        SeekerPostFixture.insert(
            jdbc, workerId, "CLOSED", CREATED_AT.plusHours(4), List.of(TODAY.plusDays(2)));
    jdbc.update("UPDATE seeker_post SET title = '관리자검색어 첫째' WHERE id = ?", first);
    jdbc.update("UPDATE seeker_post SET title = '관리자검색어 둘째' WHERE id = ?", second);
    jdbc.update("UPDATE seeker_post SET title = '관리자검색어 셋째' WHERE id = ?", wrongStatus);
    jdbc.update("UPDATE seeker_post SET title = '다른 제목' WHERE id = ?", otherTitle);

    mockMvc
        .perform(
            get("/api/admin/seeker-posts")
                .param("status", "CLOSED")
                .param("keyword", "관리자검색어")
                .param("size", "1")
                .session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.totalElements").value(2));
  }

  @Test
  @DisplayName("[SEK-05] 첫 쪽이 가득 차면 blinded=true 관리자 구직 글 건수는 가려졌고 HIDDEN이 아닌 글 수다")
  void adminListCountAppliesBlindedCondition() throws Exception {
    long second =
        SeekerPostFixture.insert(
            jdbc, otherId, "OPEN", CREATED_AT.plusHours(1), List.of(TODAY.plusDays(2)));
    SeekerPostFixture.insert(
        jdbc, posterId, "OPEN", CREATED_AT.plusHours(2), List.of(TODAY.plusDays(2)));
    long hidden =
        SeekerPostFixture.insert(
            jdbc, workerId, "HIDDEN", CREATED_AT.plusHours(3), List.of(TODAY.plusDays(2)));
    jdbc.update(
        "UPDATE seeker_post SET blinded_at = '2031-03-09 10:00:00' WHERE id IN (?, ?, ?)",
        postId,
        second,
        hidden);

    mockMvc
        .perform(
            get("/api/admin/seeker-posts")
                .param("blinded", "true")
                .param("size", "1")
                .session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.totalElements").value(2));
  }

  @Test
  @DisplayName("[SEK-05] USER가 관리자 목록과 내리기를 부르면 403 FORBIDDEN이다")
  void userIsForbidden() throws Exception {
    mockMvc
        .perform(get("/api/admin/seeker-posts").session(other))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    hide(postId, other, body(REASON))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));

    assertThat(statusOf(postId)).isEqualTo("OPEN");
  }

  @Test
  @DisplayName("[SEK-05] (E-26) 내린 글로 보낸 OFFERED 제안은 OFFERED로 남는다")
  void offeredOfferStaysOffered() throws Exception {
    long offerId = JobOfferFixture.insert(jdbc, jobId, postId, posterId, workerId, "OFFERED");

    hide(postId, admin, body(REASON)).andExpect(status().isOk());

    assertThat(
            jdbc.queryForObject("SELECT status FROM job_offer WHERE id = ?", String.class, offerId))
        .isEqualTo("OFFERED");
  }

  @Test
  @DisplayName("[SEK-05] 상태가 다른 글과 정지 회원의 글이 있을 때 관리자 목록은 status, keyword 조건만 적용하고 정지 회원의 글도 낸다")
  void adminListAppliesOnlyFilters() throws Exception {
    long suspendedId =
        MemberFixture.insert(jdbc, passwordEncoder, "suspended@farm.com", "USER", "SUSPENDED");
    long closedId =
        SeekerPostFixture.insert(
            jdbc, otherId, "CLOSED", CREATED_AT.plusDays(1), List.of(TODAY.plusDays(2)));
    long suspendedPostId =
        SeekerPostFixture.insert(
            jdbc, suspendedId, "OPEN", CREATED_AT.plusDays(2), List.of(TODAY.plusDays(2)));
    jdbc.update("UPDATE seeker_post SET title = '배 선별 가능해요' WHERE id = ?", closedId);

    mockMvc
        .perform(get("/api/admin/seeker-posts").session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(3))
        .andExpect(
            jsonPath("$.content[*].id")
                .value(contains((int) suspendedPostId, (int) closedId, (int) postId)));
    mockMvc
        .perform(get("/api/admin/seeker-posts").param("status", "OPEN").session(admin))
        .andExpect(
            jsonPath("$.content[*].id").value(contains((int) suspendedPostId, (int) postId)));
    mockMvc
        .perform(get("/api/admin/seeker-posts").param("keyword", " 선별 ").session(admin))
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[0].id").value(closedId));
    mockMvc
        .perform(
            get("/api/admin/seeker-posts")
                .param("status", "CLOSED")
                .param("keyword", "수확")
                .session(admin))
        .andExpect(jsonPath("$.totalElements").value(0));
  }

  private ResultActions hide(long id, MockHttpSession session, String body) throws Exception {
    return mockMvc.perform(
        withToken(post("/api/admin/seeker-posts/{id}/hide", id))
            .session(session)
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  private static String body(String reason) {
    return "{\"reason\":\"%s\"}".formatted(reason);
  }

  private String statusOf(long id) {
    return jdbc.queryForObject("SELECT status FROM seeker_post WHERE id = ?", String.class, id);
  }

  private String reasonOf(long id) {
    return jdbc.queryForObject(
        "SELECT hidden_reason FROM seeker_post WHERE id = ?", String.class, id);
  }
}
