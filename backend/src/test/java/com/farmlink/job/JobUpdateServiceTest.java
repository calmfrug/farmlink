package com.farmlink.job;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.farmlink.common.code.service.CommonCodeService;
import com.farmlink.common.dto.PatchField;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.common.file.FileStorage;
import com.farmlink.job.domain.JobDetailRow;
import com.farmlink.job.domain.JobPost;
import com.farmlink.job.domain.JobStatus;
import com.farmlink.job.domain.JobViewRow;
import com.farmlink.job.dto.DateSlot;
import com.farmlink.job.dto.JobUpdateRequest;
import com.farmlink.job.mapper.JobMapper;
import com.farmlink.job.service.ApplicationActivityChecker;
import com.farmlink.job.service.JobDetailConverter;
import com.farmlink.job.service.JobService;
import com.farmlink.member.domain.MemberLock;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.domain.MemberType;
import com.farmlink.member.service.MemberService;
import com.farmlink.notification.service.NotificationService;
import com.farmlink.support.OfferCheckers;
import com.farmlink.support.ReportCheckers;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.InOrder;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;

class JobUpdateServiceTest {

  private static final long JOB_ID = 5L;
  private static final long POSTER_ID = 7L;
  private static final Clock CLOCK =
      Clock.fixed(Instant.parse("2031-04-01T03:00:00Z"), ZoneId.of("Asia/Seoul"));
  private static final LocalDate TODAY = LocalDate.of(2031, 4, 1);
  private static final LocalDateTime NOW = LocalDateTime.of(2031, 4, 1, 12, 0, 0);

  private final JobMapper mapper = mock(JobMapper.class);
  private final MemberService memberService = mock(MemberService.class);
  private final CommonCodeService codes = mock(CommonCodeService.class);
  private final ApplicationActivityChecker checker = mock(ApplicationActivityChecker.class);
  private final JobPost post = mock(JobPost.class);

  private JobService service;

  @BeforeEach
  @SuppressWarnings("unchecked")
  void setUp() {
    ObjectProvider<ApplicationActivityChecker> provider = mock(ObjectProvider.class);
    when(provider.getIfAvailable(any(Supplier.class))).thenReturn(checker);
    service =
        new JobService(
            mapper,
            null,
            memberService,
            codes,
            mock(JobDetailConverter.class),
            provider,
            OfferCheckers.none(),
            ReportCheckers.none(),
            mock(FileStorage.class),
            mock(ApplicationEventPublisher.class),
            mock(NotificationService.class),
            CLOCK);
    when(memberService.lockForShare(List.of(POSTER_ID), POSTER_ID))
        .thenReturn(List.of(new MemberLock(POSTER_ID, MemberType.USER, MemberStatus.ACTIVE)));
    when(post.getId()).thenReturn(JOB_ID);
    when(post.getPosterId()).thenReturn(POSTER_ID);
    when(post.getTitle()).thenReturn("사과 수확 일손");
    when(post.getStartTime()).thenReturn(LocalTime.of(8, 0));
    when(post.getHourlyWage()).thenReturn(null);
    when(post.getFirstWorkDate()).thenReturn(TODAY.plusDays(10));
    when(post.getLastWorkDate()).thenReturn(TODAY.plusDays(10));
    when(mapper.findPostForUpdate(JOB_ID)).thenReturn(post);
    when(mapper.findViewRow(JOB_ID))
        .thenReturn(
            new JobViewRow(
                JOB_ID,
                POSTER_ID,
                JobStatus.OPEN,
                TODAY.plusDays(10),
                TODAY.plusDays(10),
                MemberStatus.ACTIVE,
                null));
    when(mapper.findWorkDates(JOB_ID)).thenReturn(List.of(TODAY.plusDays(10)));
    when(mapper.findDateSlots(JOB_ID)).thenReturn(List.of(new DateSlot(TODAY.plusDays(10), 0, 1)));
    when(mapper.findDetailRow(eq(JOB_ID), any())).thenReturn(mock(JobDetailRow.class));
  }

  @Test
  @DisplayName(
      "[JOB-01] 진행 중 지원이 없는 OPEN 공고를 수정하면 job_post FOR UPDATE만 잡고 구인자 member 잠금이나 기존 작업일 재검사 없이 저장한다")
  void updateLocksOnlyJobPost() {
    when(post.getStatus()).thenReturn(JobStatus.OPEN);
    when(checker.hasActiveApplication(JOB_ID)).thenReturn(false);

    service.update(JOB_ID, POSTER_ID, request("title", "사과 수확 일손"));

    InOrder order = inOrder(mapper);
    order.verify(mapper).findPostForUpdate(JOB_ID);
    order.verify(mapper).updatePost(post);
    verifyApplied();
    verify(memberService, never()).lockForShare(any(), any());
    verify(mapper, times(1)).findDateSlots(JOB_ID);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("restrictedFields")
  @DisplayName("[JOB-01] (E-04) APPLIED 지원이 있는 OPEN 공고에 제한 필드를 보내면 409 INVALID_STATE이고 값을 바꾸지 않는다")
  void restrictedFieldWithActiveApplicationIsConflict(String field, Object value) {
    when(post.getStatus()).thenReturn(JobStatus.OPEN);
    when(checker.hasActiveApplication(JOB_ID)).thenReturn(true);

    assertInvalidState(request(field, value));

    verify(mapper, never()).updatePost(any());
    verify(mapper, never()).deleteWorkDates(any());
  }

  @Test
  @DisplayName("[JOB-01] (E-04) ACCEPTED 지원만 있는 OPEN 공고에 기존과 같은 headcount를 보내면 409 INVALID_STATE다")
  void sameHeadcountWithAcceptedApplicationIsConflict() {
    when(post.getStatus()).thenReturn(JobStatus.OPEN);
    when(post.getHeadcount()).thenReturn(3);
    when(checker.hasActiveApplication(JOB_ID)).thenReturn(true);

    assertInvalidState(request("headcount", 3));

    verify(mapper, never()).updatePost(any());
  }

  @ParameterizedTest
  @EnumSource(
      value = JobStatus.class,
      names = {"CLOSED", "COMPLETED", "CANCELED", "HIDDEN"})
  @DisplayName(
      "[JOB-01] (E-04) CLOSED·COMPLETED·CANCELED·HIDDEN 공고의 description을 수정하면 409 INVALID_STATE다")
  void uneditableStatusIsConflict(JobStatus status) {
    when(post.getStatus()).thenReturn(status);

    assertInvalidState(request("description", "설명"));

    verify(mapper, never()).updatePost(any());
  }

  @Test
  @DisplayName(
      "[JOB-01] (E-04) 진행 중 지원이 있는 OPEN 공고의 description 수정은 구인자 잠금을 하지 않고 작업일은 응답용으로 한 번만 읽는다")
  void descriptionOnlyWithActiveApplication() {
    when(post.getStatus()).thenReturn(JobStatus.OPEN);
    when(checker.hasActiveApplication(JOB_ID)).thenReturn(true);

    service.update(JOB_ID, POSTER_ID, request("description", "설명"));

    verifyApplied();
    verify(memberService, never()).lockForShare(any(), any());
    verify(mapper, times(1)).findDateSlots(JOB_ID);
  }

  @Test
  @DisplayName("[JOB-01] 구인자가 아닌 회원이 조회할 수 있는 공고를 수정하면 403 FORBIDDEN이고 값을 바꾸지 않는다")
  void strangerIsForbidden() {
    when(mapper.findViewRow(JOB_ID))
        .thenReturn(
            new JobViewRow(
                JOB_ID,
                POSTER_ID,
                JobStatus.OPEN,
                TODAY.plusDays(10),
                TODAY.plusDays(10),
                MemberStatus.ACTIVE,
                null));

    assertThatThrownBy(() -> service.update(JOB_ID, POSTER_ID + 1, request("description", "설명")))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.FORBIDDEN));

    verify(mapper, never()).updatePost(any());
    verify(mapper, never()).deleteWorkDates(any());
  }

  private void verifyApplied() {
    verify(post)
        .applyEdit(
            any(), any(), any(), any(), any(), any(), any(), any(), any(), anyInt(), anyInt(),
            anyInt(), any(), any(), any(), any(), any(), eq(NOW));
  }

  private void assertInvalidState(JobUpdateRequest request) {
    assertThatThrownBy(() -> service.update(JOB_ID, POSTER_ID, request))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.INVALID_STATE));
  }

  static Stream<Arguments> restrictedFields() {
    return Stream.of(
        Arguments.of("title", "새 제목입니다"),
        Arguments.of("regionCode", "11"),
        Arguments.of("cropCode", "VEGETABLE"),
        Arguments.of("workTypeCode", "WEEDING"),
        Arguments.of("address", "경북 영주시"),
        Arguments.of("latitude", new BigDecimal("35.1")),
        Arguments.of("longitude", new BigDecimal("127.6")),
        Arguments.of("startTime", LocalTime.of(7, 0)),
        Arguments.of("headcount", 4),
        Arguments.of("dailyWage", 130000),
        Arguments.of("workDetail", "소 백신접종"),
        Arguments.of("workDates", List.of(TODAY.plusDays(20))));
  }

  @SuppressWarnings("unchecked")
  private static JobUpdateRequest request(String field, Object value) {
    PatchField<String> title = PatchField.absent();
    PatchField<String> region = PatchField.absent();
    PatchField<String> crop = PatchField.absent();
    PatchField<String> workType = PatchField.absent();
    PatchField<String> address = PatchField.absent();
    PatchField<BigDecimal> latitude = PatchField.absent();
    PatchField<BigDecimal> longitude = PatchField.absent();
    PatchField<LocalTime> start = PatchField.absent();
    PatchField<Integer> headcount = PatchField.absent();
    PatchField<Integer> wage = PatchField.absent();
    PatchField<String> description = PatchField.absent();
    PatchField<String> workDetail = PatchField.absent();
    PatchField<List<LocalDate>> workDates = PatchField.absent();
    switch (field) {
      case "title" -> title = PatchField.of((String) value);
      case "regionCode" -> region = PatchField.of((String) value);
      case "cropCode" -> crop = PatchField.of((String) value);
      case "workTypeCode" -> workType = PatchField.of((String) value);
      case "address" -> address = PatchField.of((String) value);
      case "latitude" -> latitude = PatchField.of((BigDecimal) value);
      case "longitude" -> longitude = PatchField.of((BigDecimal) value);
      case "startTime" -> start = PatchField.of((LocalTime) value);
      case "headcount" -> headcount = PatchField.of((Integer) value);
      case "dailyWage" -> wage = PatchField.of((Integer) value);
      case "description" -> description = PatchField.of((String) value);
      case "workDetail" -> workDetail = PatchField.of((String) value);
      case "workDates" -> workDates = PatchField.of((List<LocalDate>) value);
      default -> throw new IllegalArgumentException(field);
    }
    return new JobUpdateRequest(
        title,
        region,
        crop,
        workType,
        address,
        latitude,
        longitude,
        start,
        PatchField.absent(),
        PatchField.absent(),
        headcount,
        wage,
        PatchField.absent(),
        description,
        workDetail,
        workDates);
  }
}
