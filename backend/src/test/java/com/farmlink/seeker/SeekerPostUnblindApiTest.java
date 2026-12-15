package com.farmlink.seeker;

import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDateTime;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.ResultActions;

class SeekerPostUnblindApiTest extends JobOfferApiBase {

  private static final LocalDateTime NOW_KST = LocalDateTime.of(2031, 3, 10, 12, 0, 0);
  private static final LocalDateTime BLINDED = LocalDateTime.of(2031, 3, 9, 10, 0, 0);
  private static final String UNBLINDED_MESSAGE = "\"주말 사과 수확 가능해요\" 구직 글이 다시 검색에 나옵니다.";

  @Test
  @DisplayName(
      "[RPT-09] 가려진 구직 글을 관리자가 다시 보이게 하면 200이고 blindedAt이 null이며 blind_cleared_at이 처리 시각이고 작성자에게 SEEKER_POST_UNBLINDED 알림이 1건 생기고 검색에 다시 나온다")
  void unblindClearsNotifiesAndReturnsToSearch() throws Exception {
    blinded(postId, "OPEN");

    unblind(postId, admin)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(postId))
        .andExpect(jsonPath("$.blindedAt").value(Matchers.nullValue()));

    assertThat(column(postId, "blinded_at")).isNull();
    assertThat(column(postId, "blind_cleared_at")).isEqualTo(NOW_KST);
    assertThat(
            jdbc.queryForList(
                "SELECT message FROM notification WHERE member_id = ? AND type ="
                    + " 'SEEKER_POST_UNBLINDED' AND job_post_id IS NULL",
                String.class,
                workerId))
        .containsExactly(UNBLINDED_MESSAGE);
    mockMvc
        .perform(get("/api/seeker-posts").session(poster))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].id").value(postId));
  }

  @Test
  @DisplayName(
      "[RPT-09] 가려지지 않은 구직 글과 HIDDEN 구직 글을 다시 보이게 하면 각각 409 INVALID_STATE이고 일반회원은 403 FORBIDDEN이다")
  void invalidStateAndForbidden() throws Exception {
    long hidden = blinded(inProgressPost(otherId), "HIDDEN");

    unblind(postId, admin)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));
    unblind(hidden, admin)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("INVALID_STATE"));
    blinded(postId, "OPEN");
    unblind(postId, poster)
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    assertThat(column(postId, "blinded_at")).isEqualTo(BLINDED);
  }

  @Test
  @DisplayName("[SEK-05] 가려진 구직 글 2건과 가려지지 않은 글이 있을 때 blinded=true 목록은 가려진 2건만 가린 시각 오름차순으로 준다")
  void blindedListFiltersAndSorts() throws Exception {
    long later = blinded(postId, "OPEN");
    jdbc.update("UPDATE seeker_post SET blinded_at = ? WHERE id = ?", BLINDED.plusHours(1), later);
    long earlier = blinded(inProgressPost(otherId), "OPEN");
    long plain = inProgressPost(posterId);

    mockMvc
        .perform(get("/api/admin/seeker-posts").param("blinded", "true").session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(2))
        .andExpect(jsonPath("$.content.length()").value(2))
        .andExpect(jsonPath("$.content[0].id").value(earlier))
        .andExpect(jsonPath("$.content[1].id").value(later))
        .andExpect(jsonPath("$.content[0].blindedAt").value("2031-03-09T10:00:00+09:00"));
    mockMvc
        .perform(get("/api/admin/seeker-posts").session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(3))
        .andExpect(
            jsonPath("$.content[?(@.id == " + plain + ")].blindedAt")
                .value(Matchers.contains(Matchers.nullValue())));
  }

  @Test
  @DisplayName("[SEK-05] 가려진 구직 글을 관리자가 기존 내리기로 내리면 HIDDEN이 되고 작성자는 내린 사유를 본다")
  void hideBlindedPost() throws Exception {
    blinded(postId, "OPEN");

    mockMvc
        .perform(
            withToken(post("/api/admin/seeker-posts/{id}/hide", postId))
                .session(admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"허위 내용입니다.\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("HIDDEN"));

    mockMvc
        .perform(get("/api/seeker-posts/{id}", postId).session(worker))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("HIDDEN"))
        .andExpect(jsonPath("$.hiddenReason").value("허위 내용입니다."));
    assertThat(column(postId, "blinded_at")).isEqualTo(BLINDED);
  }

  @Test
  @DisplayName("[RPT-08] 가려진 구직 글을 가리키는 신고의 관리자 상세에는 postBlindedAt이 있고 다시 보이게 한 뒤에는 null이다")
  void reportDetailShowsPostBlindedAt() throws Exception {
    blinded(postId, "OPEN");
    jdbc.update(
        "INSERT INTO report (reporter_id, target_id, seeker_post_id, reason_type, content,"
            + " created_at) VALUES (?, ?, ?, 'BAD_POST', '부적절한 글입니다.', ?)",
        otherId,
        workerId,
        postId,
        BLINDED);
    long reportId = jdbc.queryForObject("SELECT MAX(id) FROM report", Long.class);

    mockMvc
        .perform(get("/api/admin/reports/{id}", reportId).session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.postBlindedAt").value("2031-03-09T10:00:00+09:00"));

    unblind(postId, admin).andExpect(status().isOk());

    mockMvc
        .perform(get("/api/admin/reports/{id}", reportId).session(admin))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.postBlindedAt").value(Matchers.nullValue()));
  }

  private long blinded(long id, String status) {
    jdbc.update(
        "UPDATE seeker_post SET blinded_at = ?, status = ? WHERE id = ?", BLINDED, status, id);
    return id;
  }

  private LocalDateTime column(long id, String column) {
    return jdbc.queryForObject(
        "SELECT " + column + " FROM seeker_post WHERE id = ?", LocalDateTime.class, id);
  }

  private ResultActions unblind(long id, MockHttpSession session) throws Exception {
    return mockMvc.perform(
        withToken(post("/api/admin/seeker-posts/{id}/unblind", id)).session(session));
  }
}
