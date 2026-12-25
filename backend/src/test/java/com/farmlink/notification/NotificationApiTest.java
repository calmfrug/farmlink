package com.farmlink.notification;

import static com.farmlink.support.MemberFixture.PASSWORD;
import static com.farmlink.support.SecurityTestSupport.withToken;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.farmlink.notification.domain.NotificationType;
import com.farmlink.notification.service.NotificationService;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SpyBeansIntegrationTestBase;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class NotificationApiTest extends SpyBeansIntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-04-01T03:00:00Z");
  private static final LocalDateTime NOW_KST = LocalDateTime.of(2031, 4, 1, 12, 0, 0);
  private static final long JOB_ID = 77L;
  private static final String TITLE = "사과 수확 일손 구합니다";
  private static final Instant VISIBLE_FROM = Instant.parse("2030-12-31T15:00:00Z");
  private static final Instant EXPIRED = VISIBLE_FROM.minusSeconds(1);

  @Autowired MockMvc mockMvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder encoder;
  @Autowired NotificationService notificationService;

  private long memberId;
  private long otherId;
  private MockHttpSession member;
  private MockHttpSession other;
  private MockHttpSession admin;

  @BeforeEach
  void setUp() throws Exception {
    doReturn(NOW).when(clock).instant();
    memberId = MemberFixture.insert(jdbc, encoder, "n-member@farm.com", "USER", "ACTIVE");
    otherId = MemberFixture.insert(jdbc, encoder, "n-other@farm.com", "USER", "ACTIVE");
    MemberFixture.insert(jdbc, encoder, "n-admin@farm.com", "ADMIN", "ACTIVE");
    member = login("n-member@farm.com");
    other = login("n-other@farm.com");
    admin = login("n-admin@farm.com");
  }

  @Test
  @DisplayName("[NOT-01] 내 알림 3건과 다른 회원의 알림 1건이 있을 때 목록을 조회하면 내 알림 3건만 최신순으로 온다")
  void listsOwnNotificationsNewestFirst() throws Exception {
    long oldest = notifyAt(memberId, NotificationType.JOB_CANCELED, NOW.minusSeconds(300));
    long newest = notifyAt(memberId, NotificationType.QUESTION_RECEIVED, NOW.minusSeconds(100));
    long middle = notifyAt(memberId, NotificationType.JOB_HIDDEN, NOW.minusSeconds(200));
    notifyAt(otherId, NotificationType.JOB_CANCELED, NOW.minusSeconds(50));

    mockMvc
        .perform(get("/api/notifications").session(member))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(3))
        .andExpect(
            jsonPath("$.content[*].id").value(contains((int) newest, (int) middle, (int) oldest)))
        .andExpect(jsonPath("$.content[0].type").value("QUESTION_RECEIVED"))
        .andExpect(jsonPath("$.content[0].message").value("\"" + TITLE + "\" 공고에 새 문의가 들어왔습니다."))
        .andExpect(jsonPath("$.content[0].jobPostId").value(JOB_ID))
        .andExpect(jsonPath("$.content[0].applicationId").doesNotExist())
        .andExpect(jsonPath("$.content[0].read").value(false))
        .andExpect(jsonPath("$.content[0].createdAt").value("2031-04-01T11:58:20+09:00"));
  }

  @Test
  @DisplayName("[NOT-01] 첫 쪽이 가득 차면 내 알림 건수는 회원 조건을 적용한 수다")
  void listCountAppliesMember() throws Exception {
    notifyAt(memberId, NotificationType.JOB_CANCELED, NOW.minusSeconds(30));
    notifyAt(memberId, NotificationType.JOB_HIDDEN, NOW.minusSeconds(20));
    notifyAt(otherId, NotificationType.JOB_CANCELED, NOW.minusSeconds(10));

    mockMvc
        .perform(get("/api/notifications").param("size", "1").session(member))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.totalElements").value(2));
  }

  @Test
  @DisplayName("[NOT-01] 내 알림 3건 중 1건이 읽음이면 안 읽은 개수는 2다")
  void countsUnread() throws Exception {
    notifyAt(memberId, NotificationType.JOB_CANCELED, NOW.minusSeconds(30));
    notifyAt(memberId, NotificationType.JOB_HIDDEN, NOW.minusSeconds(20));
    long read = notifyAt(memberId, NotificationType.QUESTION_RECEIVED, NOW.minusSeconds(10));
    jdbc.update("UPDATE notification SET read_at = ? WHERE id = ?", NOW_KST, read);
    notifyAt(otherId, NotificationType.JOB_CANCELED, NOW.minusSeconds(5));

    mockMvc
        .perform(get("/api/notifications/unread-count").session(member))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.count").value(2));
  }

  @Test
  @DisplayName("[NOT-01] 안 읽은 내 알림을 읽음 처리하면 200이고 read가 true이며 안 읽은 개수가 1 준다")
  void marksRead() throws Exception {
    long id = notifyAt(memberId, NotificationType.JOB_CANCELED, NOW.minusSeconds(20));
    notifyAt(memberId, NotificationType.JOB_HIDDEN, NOW.minusSeconds(10));

    markRead(id, member)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(id))
        .andExpect(jsonPath("$.read").value(true));

    mockMvc
        .perform(get("/api/notifications/unread-count").session(member))
        .andExpect(jsonPath("$.count").value(1));
  }

  @Test
  @DisplayName("[NOT-01] 이미 읽은 내 알림을 다시 읽음 처리하면 200이고 read_at이 처음 값 그대로다")
  void keepsFirstReadTime() throws Exception {
    long id = notifyAt(memberId, NotificationType.JOB_CANCELED, NOW.minusSeconds(20));
    markRead(id, member).andExpect(status().isOk());
    doReturn(NOW.plusSeconds(3600)).when(clock).instant();

    markRead(id, member).andExpect(status().isOk()).andExpect(jsonPath("$.read").value(true));

    assertThat(readAt(id)).isEqualTo(NOW_KST);
  }

  @Test
  @DisplayName("[NOT-01] 모두 읽음 처리하면 204이고 내 개수는 0, 다른 회원의 개수는 1이다")
  void marksAllRead() throws Exception {
    notifyAt(memberId, NotificationType.JOB_CANCELED, NOW.minusSeconds(20));
    notifyAt(memberId, NotificationType.JOB_HIDDEN, NOW.minusSeconds(10));
    notifyAt(otherId, NotificationType.JOB_CANCELED, NOW.minusSeconds(5));

    mockMvc
        .perform(withToken(post("/api/notifications/read-all")).session(member))
        .andExpect(status().isNoContent());

    mockMvc
        .perform(get("/api/notifications/unread-count").session(member))
        .andExpect(jsonPath("$.count").value(0));
    mockMvc
        .perform(get("/api/notifications/unread-count").session(other))
        .andExpect(jsonPath("$.count").value(1));
  }

  @Test
  @DisplayName("[NOT-01] 다른 회원의 알림을 읽음 처리하면 403 FORBIDDEN이고 그 알림은 안 읽음 그대로다")
  void cannotReadOthers() throws Exception {
    long id = notifyAt(otherId, NotificationType.JOB_CANCELED, NOW.minusSeconds(20));

    markRead(id, member)
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));

    assertThat(readAt(id)).isNull();
  }

  @Test
  @DisplayName("[NOT-01] 없는 알림 id를 읽음 처리하면 404 NOT_FOUND다")
  void unknownIdIsNotFound() throws Exception {
    markRead(999_999L, member)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));
  }

  @Test
  @DisplayName(
      "[NOT-02] GRADE_UP 알림을 받은 회원이 목록과 안 읽은 개수를 조회하고 읽음 처리하면 목록에 있고 개수에 들어가며 읽음 처리가 200이다")
  void gradeNotificationIsListedCountedAndRead() throws Exception {
    notificationService.notify(
        memberId, NotificationType.GRADE_UP, null, null, null, Map.of("grade", "일반"));
    long id =
        jdbc.queryForObject(
            "SELECT id FROM notification WHERE member_id = ?", Long.class, memberId);

    mockMvc
        .perform(get("/api/notifications").session(member))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.content[0].type").value("GRADE_UP"))
        .andExpect(
            jsonPath("$.content[0].message").value(org.hamcrest.Matchers.containsString("일반")))
        .andExpect(jsonPath("$.content[0].jobPostId").doesNotExist());
    mockMvc
        .perform(get("/api/notifications/unread-count").session(member))
        .andExpect(jsonPath("$.count").value(1));
    markRead(id, member).andExpect(status().isOk()).andExpect(jsonPath("$.read").value(true));
  }

  @Test
  @DisplayName(
      "[NOT-01] 만든 지 90일을 넘긴 내 알림 1건과 경계 안의 알림 2건이 있을 때 size=1로 조회하면 건수는 2이고 지난 알림은 오지 않는다")
  void listHidesExpired() throws Exception {
    notifyAt(memberId, NotificationType.JOB_CANCELED, EXPIRED);
    long boundary = notifyAt(memberId, NotificationType.JOB_HIDDEN, VISIBLE_FROM);
    long newest = notifyAt(memberId, NotificationType.QUESTION_RECEIVED, NOW.minusSeconds(10));

    mockMvc
        .perform(get("/api/notifications").param("size", "1").session(member))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(2))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) newest)));
    mockMvc
        .perform(get("/api/notifications").session(member))
        .andExpect(jsonPath("$.content[*].id").value(contains((int) newest, (int) boundary)));
  }

  @Test
  @DisplayName("[NOT-01] 만든 지 90일을 넘긴 안 읽은 알림은 안 읽은 개수에 들어가지 않는다")
  void unreadCountSkipsExpired() throws Exception {
    notifyAt(memberId, NotificationType.JOB_CANCELED, EXPIRED);
    notifyAt(memberId, NotificationType.JOB_HIDDEN, VISIBLE_FROM);

    mockMvc
        .perform(get("/api/notifications/unread-count").session(member))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.count").value(1));
  }

  @Test
  @DisplayName("[NOT-01] 만든 지 90일을 넘긴 내 알림을 읽음 처리하면 404 NOT_FOUND이고 안 읽음 그대로다")
  void markReadOfExpiredIsNotFound() throws Exception {
    long id = notifyAt(memberId, NotificationType.JOB_CANCELED, EXPIRED);

    markRead(id, member)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("NOT_FOUND"));

    assertThat(readAt(id)).isNull();
  }

  @Test
  @DisplayName("[NOT-01] 모두 읽음 처리하면 경계 안의 알림만 읽음이 되고 만든 지 90일을 넘긴 알림은 안 읽음 그대로다")
  void markAllReadSkipsExpired() throws Exception {
    long expired = notifyAt(memberId, NotificationType.JOB_CANCELED, EXPIRED);
    long boundary = notifyAt(memberId, NotificationType.JOB_HIDDEN, VISIBLE_FROM);

    mockMvc
        .perform(withToken(post("/api/notifications/read-all")).session(member))
        .andExpect(status().isNoContent());

    assertThat(readAt(boundary)).isEqualTo(NOW_KST);
    assertThat(readAt(expired)).isNull();
  }

  @Test
  @DisplayName("[NOT-01] 비로그인이 목록을 조회하면 401 UNAUTHORIZED이고 ADMIN이면 403 FORBIDDEN이다")
  void anonymousAndAdminAreDenied() throws Exception {
    mockMvc
        .perform(get("/api/notifications"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

    mockMvc
        .perform(get("/api/notifications").session(admin))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
  }

  private long notifyAt(long receiverId, NotificationType type, Instant at) {
    doReturn(at).when(clock).instant();
    notificationService.notify(receiverId, type, JOB_ID, null, TITLE);
    doReturn(NOW).when(clock).instant();
    List<Long> ids =
        jdbc.queryForList(
            "SELECT id FROM notification WHERE member_id = ? AND type = ? ORDER BY id DESC",
            Long.class,
            receiverId,
            type.name());
    return ids.get(0);
  }

  private LocalDateTime readAt(long id) {
    return jdbc.queryForObject(
        "SELECT read_at FROM notification WHERE id = ?", LocalDateTime.class, id);
  }

  private ResultActions markRead(long id, MockHttpSession session) throws Exception {
    return mockMvc.perform(withToken(post("/api/notifications/{id}/read", id)).session(session));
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
