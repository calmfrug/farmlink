package com.farmlink.seeker.service;

import com.farmlink.common.code.service.CommonCodeService;
import com.farmlink.common.config.ClockConfig;
import com.farmlink.common.dto.CursorPage;
import com.farmlink.common.dto.CursorRequest;
import com.farmlink.common.dto.PageRequest;
import com.farmlink.common.dto.PageResponse;
import com.farmlink.common.dto.PatchField;
import com.farmlink.common.dto.ReasonRequest;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.common.exception.FieldError;
import com.farmlink.common.rating.RatingAverage;
import com.farmlink.common.search.LikeEscaper;
import com.farmlink.job.domain.WageType;
import com.farmlink.job.dto.JobInputRules;
import com.farmlink.job.dto.Viewer;
import com.farmlink.member.service.MemberService;
import com.farmlink.notification.domain.NotificationType;
import com.farmlink.notification.service.NotificationService;
import com.farmlink.seeker.domain.SeekerPost;
import com.farmlink.seeker.domain.SeekerPostCursor;
import com.farmlink.seeker.domain.SeekerPostDateRow;
import com.farmlink.seeker.domain.SeekerPostRow;
import com.farmlink.seeker.domain.SeekerPostStatus;
import com.farmlink.seeker.dto.SeekerPostDetail;
import com.farmlink.seeker.dto.SeekerPostInputRules;
import com.farmlink.seeker.dto.SeekerPostRequest;
import com.farmlink.seeker.dto.SeekerPostSearchRequest;
import com.farmlink.seeker.dto.SeekerPostSummary;
import com.farmlink.seeker.dto.SeekerPostUpdateRequest;
import com.farmlink.seeker.dto.SeekerSummary;
import com.farmlink.seeker.mapper.SeekerPostMapper;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SeekerPostService {

  private static final int BLIND_REVIEW_DAYS = 7;
  private static final int SCAN_MAX = 20_000;
  private static final String OPEN_POST_EXISTS = "이미 게시 중인 구직 글이 있어요. 그 글을 고치거나 마감한 뒤 새로 써 주세요.";

  private final SeekerPostMapper mapper;
  private final MemberService memberService;
  private final CommonCodeService commonCodeService;
  private final NotificationService notificationService;
  private final Clock clock;

  public SeekerPostService(
      SeekerPostMapper mapper,
      MemberService memberService,
      CommonCodeService commonCodeService,
      NotificationService notificationService,
      Clock clock) {
    this.mapper = mapper;
    this.memberService = memberService;
    this.commonCodeService = commonCodeService;
    this.notificationService = notificationService;
    this.clock = clock;
  }

  @Transactional
  public SeekerPostDetail create(Long memberId, SeekerPostRequest request) {
    LocalDateTime now = now();
    LocalDate today = now.toLocalDate();
    memberService.lockForShare(List.of(memberId), memberId);
    commonCodeService.requireActive("REGION", request.regionCode(), "regionCode");
    if (request.workTypeCode() != null) {
      commonCodeService.requireActive("WORK_TYPE", request.workTypeCode(), "workTypeCode");
    }
    List<LocalDate> dates = validDates(request.availableDates(), today);
    if (mapper.countByMemberSince(memberId, today.atStartOfDay())
        >= SeekerPostInputRules.POSTS_PER_DAY_MAX) {
      throw new BusinessException(ErrorCode.DAILY_LIMIT);
    }
    SeekerPost open = mapper.findOpenByMemberForUpdate(memberId);
    if (open != null) {
      if (open.isInProgress(today)) {
        throw duplicate();
      }
      mapper.close(open.getId(), now);
    }
    SeekerPost post =
        SeekerPost.create(
            memberId,
            request.title(),
            request.regionCode(),
            request.workTypeCode(),
            request.desiredWage(),
            request.desiredWageType(),
            request.intro(),
            dates.get(0),
            dates.get(dates.size() - 1),
            now);
    try {
      mapper.insert(post);
    } catch (DuplicateKeyException e) {
      throw duplicate();
    }
    mapper.insertDates(post.getId(), dates);
    return detailForAuthor(post.getId(), today);
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public SeekerPost lockForUpdate(Long postId) {
    SeekerPost post = mapper.findByIdForUpdate(postId);
    if (post == null) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    return post;
  }

  @Transactional
  public SeekerPostDetail update(Long postId, Long memberId, SeekerPostUpdateRequest request) {
    SeekerPost post = lockOwnedForUpdate(postId, memberId);
    if (request.hasNoFields()) {
      throw new BusinessException(ErrorCode.INVALID_INPUT);
    }
    requireOpen(post);
    LocalDateTime now = now();
    LocalDate today = now.toLocalDate();
    String regionCode = pick(request.regionCode(), post.getRegionCode());
    String workTypeCode = pick(request.workTypeCode(), post.getWorkTypeCode());
    if (!request.regionCode().isAbsent()) {
      commonCodeService.requireActive("REGION", regionCode, "regionCode");
    }
    if (request.workTypeCode().isValue()) {
      commonCodeService.requireActive("WORK_TYPE", workTypeCode, "workTypeCode");
    }
    List<LocalDate> dates =
        request.availableDates().isValue()
            ? validDates(request.availableDates().value(), today)
            : null;
    WageType desiredWageType = pick(request.desiredWageType(), post.getDesiredWageType());
    requireDesiredWage(request.desiredWage(), desiredWageType, post.getDesiredWageType());
    post.applyEdit(
        pick(request.title(), post.getTitle()),
        regionCode,
        workTypeCode,
        pick(request.desiredWage(), post.getDesiredWage()),
        desiredWageType,
        pick(request.intro(), post.getIntro()),
        dates == null ? post.getFirstAvailableDate() : dates.get(0),
        dates == null ? post.getLastAvailableDate() : dates.get(dates.size() - 1),
        now);
    mapper.update(post);
    if (dates != null) {
      mapper.deleteDates(postId);
      mapper.insertDates(postId, dates);
    }
    return detailForAuthor(postId, today);
  }

  @Transactional
  public SeekerPostDetail close(Long postId, Long memberId) {
    SeekerPost post = lockOwnedForUpdate(postId, memberId);
    requireOpen(post);
    LocalDateTime now = now();
    mapper.close(postId, now);
    return detailForAuthor(postId, now.toLocalDate());
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void clearIntroOf(Long memberId) {
    LocalDateTime now = now();
    for (Long postId : mapper.findIdsByMember(memberId)) {
      mapper.clearIntro(postId, now);
    }
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void closeOpenOfMember(Long memberId) {
    SeekerPost open = mapper.findOpenByMemberForUpdate(memberId);
    if (open != null) {
      mapper.close(open.getId(), now());
    }
  }

  @Transactional(readOnly = true)
  public PageResponse<SeekerPostSummary> listMine(
      Long memberId, SeekerPostStatus status, PageRequest page) {
    LocalDate today = LocalDate.now(clock);
    List<SeekerPostSummary> content =
        mapper.findMine(memberId, status, today, page.size(), page.offset()).stream()
            .map(row -> toSummary(row, today, true))
            .toList();
    return PageResponse.of(content, page, () -> mapper.countMine(memberId, status));
  }

  @Transactional(readOnly = true)
  public SeekerPostDetail get(Long postId, Viewer viewer) {
    LocalDate today = LocalDate.now(clock);
    SeekerPostRow row = mapper.findDetailRow(postId, today);
    if (row == null) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    boolean mine = viewer.isMember(row.memberId());
    if (!mine && !viewer.admin() && !mapper.isVisibleTo(postId, viewer.memberId())) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    return toDetail(row, today, mine, mine || viewer.admin(), !mine && !viewer.admin());
  }

  @Transactional(readOnly = true)
  public CursorPage<SeekerPostSummary> search(
      SeekerPostSearchRequest request, Viewer viewer, CursorRequest page) {
    LocalDate today = LocalDate.now(clock);
    Long blockViewerId = viewer.admin() ? null : viewer.memberId();
    String likeKeyword = request.keyword() == null ? null : LikeEscaper.escape(request.keyword());
    SeekerPostCursor after = page.cursor() == null ? null : SeekerPostCursor.parse(page.cursor());
    SeekerPostCursor scanEnd = request.hasCondition() ? findScanEnd(after) : null;
    List<SeekerPostRow> found =
        mapper.search(
            blockViewerId,
            likeKeyword,
            request.searchType().name(),
            request.regionCode(),
            request.workTypeCode(),
            request.dateFrom(),
            request.dateTo(),
            request.maxWage(),
            request.wageType(),
            request.availableOn(),
            after,
            scanEnd,
            today,
            page.size() + 1);
    List<SeekerPostRow> rows = found.subList(0, Math.min(found.size(), page.size()));
    SeekerPostCursor next =
        found.size() > page.size() ? SeekerPostCursor.after(rows.getLast()) : scanEnd;
    Map<Long, List<LocalDate>> matched = matchedDates(rows, request.availableOn(), today);
    return new CursorPage<>(
        rows.stream().map(row -> toSummary(row, today, false, matched.get(row.id()))).toList(),
        next == null ? null : next.encode());
  }

  private Map<Long, List<LocalDate>> matchedDates(
      List<SeekerPostRow> rows, List<LocalDate> availableOn, LocalDate today) {
    if (availableOn == null || rows.isEmpty()) {
      return Map.of();
    }
    List<Long> ids = rows.stream().map(SeekerPostRow::id).toList();
    return mapper.findMatchedDates(ids, availableOn, today).stream()
        .collect(
            Collectors.groupingBy(
                SeekerPostDateRow::seekerPostId,
                Collectors.mapping(SeekerPostDateRow::availableDate, Collectors.toList())));
  }

  private SeekerPostCursor findScanEnd(SeekerPostCursor after) {
    List<SeekerPostCursor> endAndNext = mapper.findScanEndAndNext(after, SCAN_MAX - 1);
    return endAndNext.size() < 2 ? null : endAndNext.getFirst();
  }

  @Transactional(readOnly = true)
  public PageResponse<SeekerPostSummary> listForAdmin(
      SeekerPostStatus status, String keyword, boolean blinded, PageRequest page) {
    LocalDate today = LocalDate.now(clock);
    String stripped = keyword == null ? "" : keyword.strip();
    String likeKeyword = stripped.isEmpty() ? null : LikeEscaper.escape(stripped);
    List<SeekerPostSummary> content =
        mapper
            .findForAdmin(status, likeKeyword, blinded, today, page.size(), page.offset())
            .stream()
            .map(row -> toSummary(row, today, true))
            .toList();
    return PageResponse.of(content, page, () -> mapper.countForAdmin(status, likeKeyword, blinded));
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public boolean blind(Long postId, LocalDateTime now) {
    SeekerPost post = lockForUpdate(postId);
    if (post.getStatus() != SeekerPostStatus.OPEN || post.getBlindedAt() != null) {
      return false;
    }
    mapper.blindPost(postId, now);
    notificationService.notify(
        post.getMemberId(), NotificationType.SEEKER_POST_BLINDED, null, null, post.getTitle());
    return true;
  }

  @Transactional
  public SeekerPostDetail unblind(Long postId, Long adminId) {
    LocalDateTime now = now();
    if (!restoreBlind(postId, now)) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    return toDetail(
        mapper.findDetailRow(postId, now.toLocalDate()), now.toLocalDate(), false, true, false);
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public int restoreExpiredBlinds(LocalDate targetDate) {
    LocalDateTime now = now();
    LocalDateTime before = targetDate.minusDays(BLIND_REVIEW_DAYS - 1).atStartOfDay();
    int restored = 0;
    for (Long postId : mapper.findExpiredBlindIds(before)) {
      if (restoreBlind(postId, now)) {
        restored++;
      }
    }
    return restored;
  }

  private boolean restoreBlind(Long postId, LocalDateTime now) {
    SeekerPost post = lockForUpdate(postId);
    if (post.getBlindedAt() == null || post.getStatus() == SeekerPostStatus.HIDDEN) {
      return false;
    }
    mapper.unblindPost(postId, now);
    notificationService.notify(
        post.getMemberId(), NotificationType.SEEKER_POST_UNBLINDED, null, null, post.getTitle());
    return true;
  }

  @Transactional
  public SeekerPostDetail hide(Long postId, ReasonRequest request, Long adminId) {
    memberService.lockForShare(List.of(adminId), adminId);
    SeekerPost post = mapper.findByIdForUpdate(postId);
    if (post == null) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    if (post.getStatus() == SeekerPostStatus.HIDDEN) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    LocalDateTime now = now();
    mapper.hide(postId, request.reason(), adminId, now);
    notificationService.notify(
        post.getMemberId(), NotificationType.SEEKER_POST_HIDDEN, null, null, post.getTitle());
    return toDetail(
        mapper.findDetailRow(postId, now.toLocalDate()), now.toLocalDate(), false, true, false);
  }

  private SeekerPost lockOwnedForUpdate(Long postId, Long memberId) {
    SeekerPost post = mapper.findByIdForUpdate(postId);
    if (post == null) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    if (!post.getMemberId().equals(memberId)) {
      throw new BusinessException(
          mapper.isVisibleTo(postId, memberId) ? ErrorCode.FORBIDDEN : ErrorCode.NOT_FOUND);
    }
    return post;
  }

  private static void requireOpen(SeekerPost post) {
    if (post.getStatus() != SeekerPostStatus.OPEN) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
  }

  private static void requireDesiredWage(
      PatchField<Integer> desiredWage, WageType type, WageType currentType) {
    if (desiredWage.isAbsent() && type != currentType) {
      throw invalidDesiredWage(JobInputRules.REQUIRED);
    }
    if (desiredWage.isValue()
        && !SeekerPostInputRules.desiredWageAllowed(type, desiredWage.value())) {
      throw invalidDesiredWage(SeekerPostInputRules.desiredWageMessage(type));
    }
  }

  private static BusinessException invalidDesiredWage(String message) {
    return new BusinessException(
        ErrorCode.INVALID_INPUT,
        ErrorCode.INVALID_INPUT.message(),
        List.of(new FieldError("desiredWage", message)));
  }

  private SeekerPostDetail detailForAuthor(Long postId, LocalDate today) {
    return toDetail(mapper.findDetailRow(postId, today), today, true, true, false);
  }

  private SeekerPostDetail toDetail(
      SeekerPostRow row, LocalDate today, boolean mine, boolean showHidden, boolean viewerIsUser) {
    SeekerPostSummary summary = toSummary(row, today, false);
    return new SeekerPostDetail(
        summary.id(),
        summary.title(),
        summary.regionCode(),
        summary.regionName(),
        summary.workTypeCode(),
        summary.workTypeName(),
        summary.desiredWage(),
        summary.desiredWageType(),
        summary.firstAvailableDate(),
        summary.lastAvailableDate(),
        summary.availableDayCount(),
        summary.status(),
        summary.inProgress(),
        summary.seeker(),
        summary.createdAt(),
        row.intro(),
        mapper.findDates(row.id()),
        showHidden ? row.hiddenReason() : null,
        showHidden ? toOffset(row.hiddenAt()) : null,
        mine,
        viewerIsUser && summary.inProgress(),
        summary.blindedAt());
  }

  private static SeekerPostSummary toSummary(
      SeekerPostRow row, LocalDate today, boolean showHiddenReason) {
    return toSummary(row, today, showHiddenReason, null);
  }

  private static SeekerPostSummary toSummary(
      SeekerPostRow row, LocalDate today, boolean showHiddenReason, List<LocalDate> matchedDates) {
    return new SeekerPostSummary(
        row.id(),
        row.title(),
        row.regionCode(),
        row.regionName(),
        row.workTypeCode(),
        row.workTypeName(),
        row.desiredWage(),
        row.desiredWageType(),
        matchedDates,
        row.firstAvailableDate(),
        row.lastAvailableDate(),
        row.availableDayCount(),
        row.status(),
        row.status() == SeekerPostStatus.OPEN && !row.lastAvailableDate().isBefore(today),
        new SeekerSummary(
            row.memberId(),
            row.seekerName(),
            row.seekerGradeCode(),
            RatingAverage.of(row.seekerRatingSum(), row.seekerReviewCount()),
            row.seekerCompletedCount(),
            row.seekerNoShowCount90d()),
        toOffset(row.createdAt()),
        showHiddenReason ? row.hiddenReason() : null,
        toOffset(row.blindedAt()));
  }

  private static OffsetDateTime toOffset(LocalDateTime time) {
    return time == null ? null : time.atZone(ClockConfig.SERVICE_ZONE).toOffsetDateTime();
  }

  private static <T> T pick(PatchField<T> field, T current) {
    return field.isAbsent() ? current : field.value();
  }

  private LocalDateTime now() {
    return LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
  }

  private static List<LocalDate> validDates(List<LocalDate> requested, LocalDate today) {
    LocalDate last = today.plusDays(JobInputRules.WORK_DATES_WINDOW_DAYS);
    if (requested.stream().anyMatch(d -> !d.isAfter(today) || d.isAfter(last))) {
      throw invalidDates(SeekerPostInputRules.AVAILABLE_DATES_RANGE_MESSAGE);
    }
    if (requested.isEmpty()) {
      throw invalidDates(SeekerPostInputRules.AVAILABLE_DATES_EMPTY_MESSAGE);
    }
    if (requested.size() > JobInputRules.WORK_DATES_MAX) {
      throw invalidDates(SeekerPostInputRules.AVAILABLE_DATES_TOO_MANY_MESSAGE);
    }
    if (new HashSet<>(requested).size() != requested.size()) {
      throw invalidDates(SeekerPostInputRules.AVAILABLE_DATES_DUPLICATE_MESSAGE);
    }
    return requested.stream().sorted().toList();
  }

  private static BusinessException invalidDates(String message) {
    return new BusinessException(
        ErrorCode.INVALID_INPUT,
        ErrorCode.INVALID_INPUT.message(),
        List.of(new FieldError("availableDates", message)));
  }

  private static BusinessException duplicate() {
    return new BusinessException(ErrorCode.DUPLICATE, OPEN_POST_EXISTS);
  }
}
