package com.farmlink.seeker;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.farmlink.common.code.service.CommonCodeService;
import com.farmlink.common.dto.CursorPage;
import com.farmlink.common.dto.CursorRequest;
import com.farmlink.common.dto.PageRequest;
import com.farmlink.common.dto.PageResponse;
import com.farmlink.common.dto.PatchField;
import com.farmlink.common.dto.ReasonRequest;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.job.domain.WageType;
import com.farmlink.job.dto.Viewer;
import com.farmlink.member.service.MemberService;
import com.farmlink.notification.service.NotificationService;
import com.farmlink.seeker.dto.SeekerPostDetail;
import com.farmlink.seeker.dto.SeekerPostRequest;
import com.farmlink.seeker.dto.SeekerPostSearchRequest;
import com.farmlink.seeker.dto.SeekerPostSummary;
import com.farmlink.seeker.dto.SeekerPostUpdateRequest;
import com.farmlink.seeker.mapper.SeekerPostMapper;
import com.farmlink.seeker.service.SeekerPostService;
import com.farmlink.support.IntegrationTestBase;
import com.farmlink.support.MemberFixture;
import com.farmlink.support.SeekerPostFixture;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class SeekerPostServiceTest extends IntegrationTestBase {

  private static final Instant NOW = Instant.parse("2031-03-10T03:00:00Z");
  private static final LocalDate TODAY = LocalDate.of(2031, 3, 10);
  private static final LocalDateTime NOW_KST = LocalDateTime.of(2031, 3, 10, 12, 0);
  private static final LocalDateTime CREATED_AT = LocalDateTime.of(2031, 3, 1, 9, 0);

  @Autowired SeekerPostMapper mapper;
  @Autowired MemberService memberService;
  @Autowired CommonCodeService commonCodeService;
  @Autowired NotificationService notificationService;
  @Autowired JdbcTemplate jdbc;
  @Autowired PasswordEncoder passwordEncoder;

  private SeekerPostService service;
  private long memberId;
  private long otherId;

  @BeforeEach
  void setUp() {
    service =
        new SeekerPostService(
            mapper,
            memberService,
            commonCodeService,
            notificationService,
            Clock.fixed(NOW, ZoneId.of("Asia/Seoul")));
    memberId = MemberFixture.insert(jdbc, passwordEncoder, "seeker@farm.com", "USER", "ACTIVE");
    otherId = MemberFixture.insert(jdbc, passwordEncoder, "other@farm.com", "USER", "ACTIVE");
  }

  @Test
  @DisplayName("[SEK-01] Clock 고정, 등록하면 createdAt과 seeker_post의 created_at·updated_at이 고정 시각이다")
  void createRecordsFixedTime() {
    SeekerPostDetail created =
        service.create(
            memberId,
            new SeekerPostRequest(
                "주말 사과 수확 가능해요",
                "47",
                null,
                120000,
                WageType.DAILY,
                List.of(TODAY.plusDays(1)),
                null));

    assertThat(created.createdAt().toInstant()).isEqualTo(NOW);
    Map<String, Object> row =
        jdbc.queryForMap(
            "SELECT created_at, updated_at FROM seeker_post WHERE id = ?", created.id());
    assertThat(row.get("created_at")).isEqualTo(NOW_KST);
    assertThat(row.get("updated_at")).isEqualTo(NOW_KST);
  }

  @Test
  @DisplayName(
      "[SEK-03] (E-26) Clock 고정, 회원의 OPEN 구직 글을 마감하면 status가 CLOSED이고 closed_at·updated_at이 고정 시각이다")
  void closeOpenOfMemberRecordsFixedTime() {
    long id = openPost(memberId, List.of(TODAY.plusDays(2)));
    long otherPost = openPost(otherId, List.of(TODAY.plusDays(2)));

    service.closeOpenOfMember(memberId);

    Map<String, Object> row =
        jdbc.queryForMap("SELECT status, closed_at, updated_at FROM seeker_post WHERE id = ?", id);
    assertThat(row)
        .containsEntry("status", "CLOSED")
        .containsEntry("closed_at", NOW_KST)
        .containsEntry("updated_at", NOW_KST);
    assertThat(
            jdbc.queryForObject(
                "SELECT status FROM seeker_post WHERE id = ?", String.class, otherPost))
        .isEqualTo("OPEN");
  }

  @Test
  @DisplayName("[SEK-03] (E-26) OPEN 구직 글이 없는 회원의 마감은 오류 없이 지나간다")
  void closeOpenOfMemberWithoutPostDoesNothing() {
    service.closeOpenOfMember(memberId);

    assertThat(
            jdbc.queryForObject(
                "SELECT COUNT(*) FROM seeker_post WHERE member_id = ?", Integer.class, memberId))
        .isZero();
  }

  @Test
  @DisplayName("[SEK-01] Clock 고정, 작성자가 수정하면 updated_at이 고정 시각이다")
  void updateRecordsFixedTime() {
    long id = openPost(memberId, List.of(TODAY.plusDays(2)));

    service.update(id, memberId, titleOnly());

    assertThat(updatedAt(id)).isEqualTo(NOW_KST);
  }

  @Test
  @DisplayName("[SEK-01] Clock 고정, 작성자가 마감하면 closed_at·updated_at이 고정 시각이다")
  void closeRecordsFixedTime() {
    long id = openPost(memberId, List.of(TODAY.plusDays(2)));

    SeekerPostDetail closed = service.close(id, memberId);

    assertThat(closed.status().name()).isEqualTo("CLOSED");
    Map<String, Object> row =
        jdbc.queryForMap("SELECT closed_at, updated_at FROM seeker_post WHERE id = ?", id);
    assertThat(row.get("closed_at")).isEqualTo(NOW_KST);
    assertThat(row.get("updated_at")).isEqualTo(NOW_KST);
  }

  @Test
  @DisplayName("[SEK-01] Clock 고정, 마지막 날짜가 고정 오늘의 어제인 OPEN 글은 내 목록에서 inProgress가 false다")
  void listMineJudgesInProgressByFixedToday() {
    openPost(memberId, List.of(TODAY.minusDays(1)));

    PageResponse<SeekerPostSummary> page = service.listMine(memberId, null, new PageRequest(0, 20));

    assertThat(page.content())
        .singleElement()
        .satisfies(s -> {
          assertThat(s.lastAvailableDate()).isEqualTo(TODAY.minusDays(1));
          assertThat(s.inProgress()).isFalse();
        });
  }

  @Test
  @DisplayName("[SEK-01] 다른 회원이 보이는 OPEN 글을 수정하면 403 FORBIDDEN이고 글이 바뀌지 않는다")
  void strangerUpdateIsForbidden() {
    long id = openPost(otherId, List.of(TODAY.plusDays(2)));

    assertThatThrownBy(() -> service.update(id, memberId, titleOnly()))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.FORBIDDEN));

    assertThat(updatedAt(id)).isEqualTo(CREATED_AT);
  }

  @Test
  @DisplayName("[SEK-01] 다른 회원이 보이는 OPEN 글을 마감하면 403 FORBIDDEN이고 OPEN으로 남는다")
  void strangerCloseIsForbidden() {
    long id = openPost(otherId, List.of(TODAY.plusDays(2)));

    assertThatThrownBy(() -> service.close(id, memberId))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.FORBIDDEN));

    assertThat(jdbc.queryForObject("SELECT status FROM seeker_post WHERE id = ?", String.class, id))
        .isEqualTo("OPEN");
  }

  @Test
  @DisplayName("[SEK-02] Clock 고정, 검색은 마지막 날짜가 고정 오늘인 글을 포함하고 어제인 글을 뺀다")
  void searchJudgesInProgressByFixedToday() {
    long endsToday = openPost(otherId, List.of(TODAY));
    long thirdId = MemberFixture.insert(jdbc, passwordEncoder, "third@farm.com", "USER", "ACTIVE");
    openPost(thirdId, List.of(TODAY.minusDays(1)));

    CursorPage<SeekerPostSummary> page =
        service.search(
            new SeekerPostSearchRequest(null, null, null, null, null, null, null, null, null),
            new Viewer(memberId, false),
            new CursorRequest(null, 20));

    assertThat(page.content())
        .singleElement()
        .satisfies(s -> {
          assertThat(s.id()).isEqualTo(endsToday);
          assertThat(s.lastAvailableDate()).isEqualTo(TODAY);
          assertThat(s.inProgress()).isTrue();
        });
  }

  @Test
  @DisplayName("[SEK-02] 진행 중 글의 offerable은 다른 USER에게 true, 작성자와 관리자에게 false다")
  void offerableDependsOnViewer() {
    long id = openPost(memberId, List.of(TODAY.plusDays(2)));
    long adminId = MemberFixture.insert(jdbc, passwordEncoder, "admin@farm.com", "ADMIN", "ACTIVE");

    assertThat(service.get(id, new Viewer(otherId, false)).offerable()).isTrue();
    assertThat(service.get(id, new Viewer(memberId, false)).offerable()).isFalse();
    assertThat(service.get(id, new Viewer(adminId, true)).offerable()).isFalse();
  }

  @Test
  @DisplayName(
      "[SEK-05] Clock 고정, 관리자가 내리면 hidden_at·updated_at이 고정 시각이고 처리 관리자 member FOR SHARE → 구직 글 FOR UPDATE 순서로 잠근다")
  void hideRecordsFixedTimeAndLocksInOrder() {
    long adminId = MemberFixture.insert(jdbc, passwordEncoder, "admin@farm.com", "ADMIN", "ACTIVE");
    long id = openPost(memberId, List.of(TODAY.plusDays(2)));
    SeekerPostMapper spiedMapper = mock(SeekerPostMapper.class, delegatesTo(mapper));
    MemberService spiedMembers = mock(MemberService.class, delegatesTo(memberService));
    SeekerPostService hiding =
        new SeekerPostService(
            spiedMapper,
            spiedMembers,
            commonCodeService,
            notificationService,
            Clock.fixed(NOW, ZoneId.of("Asia/Seoul")));

    SeekerPostDetail hidden = hiding.hide(id, new ReasonRequest("부적절한 소개 문구"), adminId);

    assertThat(hidden.hiddenAt().toInstant()).isEqualTo(NOW);
    Map<String, Object> row =
        jdbc.queryForMap("SELECT hidden_at, updated_at FROM seeker_post WHERE id = ?", id);
    assertThat(row.get("hidden_at")).isEqualTo(NOW_KST);
    assertThat(row.get("updated_at")).isEqualTo(NOW_KST);
    InOrder order = inOrder(spiedMembers, spiedMapper);
    order.verify(spiedMembers).lockForShare(List.of(adminId), adminId);
    order.verify(spiedMapper).findByIdForUpdate(id);
    verify(spiedMapper).hide(id, "부적절한 소개 문구", adminId, NOW_KST);
  }

  @Test
  @DisplayName("[SEK-05] Clock 고정, 관리자 목록은 마지막 날짜가 고정 오늘의 어제인 OPEN 글의 inProgress를 false로 낸다")
  void listForAdminJudgesInProgressByFixedToday() {
    openPost(memberId, List.of(TODAY.minusDays(1)));

    SeekerPostMapper spiedMapper = mock(SeekerPostMapper.class, delegatesTo(mapper));
    SeekerPostService listing =
        new SeekerPostService(
            spiedMapper,
            memberService,
            commonCodeService,
            notificationService,
            Clock.fixed(NOW, ZoneId.of("Asia/Seoul")));

    PageResponse<SeekerPostSummary> page =
        listing.listForAdmin(null, null, false, new PageRequest(0, 20));

    assertThat(page.content()).singleElement().satisfies(s -> assertThat(s.inProgress()).isFalse());
    verify(spiedMapper).findForAdmin(null, null, false, TODAY, 20, 0L);
  }

  private long openPost(long ownerId, List<LocalDate> dates) {
    return SeekerPostFixture.insert(jdbc, ownerId, "OPEN", CREATED_AT, dates);
  }

  private static SeekerPostUpdateRequest titleOnly() {
    return new SeekerPostUpdateRequest(
        PatchField.of("주말 배 수확도 가능해요"), null, null, null, null, null, null);
  }

  private LocalDateTime updatedAt(long id) {
    return jdbc.queryForObject(
        "SELECT updated_at FROM seeker_post WHERE id = ?", LocalDateTime.class, id);
  }
}
