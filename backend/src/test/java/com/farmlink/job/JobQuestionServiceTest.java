package com.farmlink.job;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.farmlink.common.block.MemberBlockPolicy;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.job.domain.JobPost;
import com.farmlink.job.domain.JobQuestion;
import com.farmlink.job.domain.JobQuestionRow;
import com.farmlink.job.domain.JobStatus;
import com.farmlink.job.domain.JobViewRow;
import com.farmlink.job.dto.JobAnswerRequest;
import com.farmlink.job.dto.JobQuestionItem;
import com.farmlink.job.dto.JobQuestionRequest;
import com.farmlink.job.dto.JobView;
import com.farmlink.job.dto.Viewer;
import com.farmlink.job.mapper.JobMapper;
import com.farmlink.job.mapper.JobQuestionMapper;
import com.farmlink.job.service.JobQuestionService;
import com.farmlink.job.service.JobService;
import com.farmlink.member.domain.MemberLock;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.domain.MemberType;
import com.farmlink.member.service.MemberService;
import com.farmlink.notification.service.NotificationService;
import com.farmlink.support.MemberLockAnswer;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

class JobQuestionServiceTest {

  private static final long JOB_ID = 5L;
  private static final long POSTER_ID = 7L;
  private static final long ASKER_ID = 9L;
  private static final long QUESTION_ID = 11L;
  private static final Clock CLOCK =
      Clock.fixed(Instant.parse("2031-04-01T03:00:00Z"), ZoneId.of("Asia/Seoul"));
  private static final LocalDateTime NOW = LocalDateTime.of(2031, 4, 1, 12, 0, 0);
  private static final LocalDate FIRST_WORK_DATE = LocalDate.of(2031, 4, 5);
  private static final String ANSWER = "네, 창고 앞 공터에 세우시면 됩니다.";

  private final JobQuestionMapper mapper = mock(JobQuestionMapper.class);
  private final JobMapper jobMapper = mock(JobMapper.class);
  private final JobService jobService = mock(JobService.class);
  private final MemberService memberService = mock(MemberService.class);
  private final MemberBlockPolicy blockPolicy = mock(MemberBlockPolicy.class);
  private final JobQuestionService service =
      new JobQuestionService(
          mapper,
          jobMapper,
          jobService,
          memberService,
          new StaticListableBeanFactory(Map.of("blockPolicy", blockPolicy))
              .getBeanProvider(MemberBlockPolicy.class),
          mock(NotificationService.class),
          CLOCK);

  @Test
  @DisplayName(
      "[JOB-06] 문의 등록은 공고 lockForShare, 조회 가능 확인, 질문자·구인자 회원 lockForShare, 차단 확인, INSERT 순서로 호출한다")
  void createLocksInOrder() {
    givenOpenJob();
    givenMembers();
    when(mapper.findRowById(any())).thenReturn(row(null));

    service.create(JOB_ID, ASKER_ID, new JobQuestionRequest("주차할 곳이 있나요?"));

    InOrder order = inOrder(jobService, memberService, blockPolicy, mapper);
    order.verify(jobService).lockForShare(JOB_ID);
    order.verify(jobService).requireViewable(JOB_ID, new Viewer(ASKER_ID, false));
    order.verify(memberService).lockForShare(List.of(ASKER_ID, POSTER_ID), ASKER_ID);
    order.verify(blockPolicy).isBlocked(ASKER_ID, POSTER_ID);
    order.verify(mapper).insert(any());
  }

  @Test
  @DisplayName("[JOB-06] 문의 등록은 주입한 Clock의 초 단위 시각을 created_at으로 넣는다")
  void createRecordsClockTime() {
    givenOpenJob();
    givenMembers();
    when(mapper.findRowById(any())).thenReturn(row(null));

    JobQuestionItem item = service.create(JOB_ID, ASKER_ID, new JobQuestionRequest("주차할 곳이 있나요?"));

    ArgumentCaptor<JobQuestion> inserted = ArgumentCaptor.forClass(JobQuestion.class);
    verify(mapper).insert(inserted.capture());
    assertThat(inserted.getValue().getCreatedAt()).isEqualTo(NOW);
    assertThat(inserted.getValue().getJobPostId()).isEqualTo(JOB_ID);
    assertThat(inserted.getValue().getAskerId()).isEqualTo(ASKER_ID);
    assertThat(inserted.getValue().getContent()).isEqualTo("주차할 곳이 있나요?");
    assertThat(item.deletable()).isTrue();
  }

  @Test
  @DisplayName("[JOB-06] 다른 회원의 문의를 지우면 403 FORBIDDEN이고 DELETE하지 않는다")
  void deleteByOtherMemberIsForbidden() {
    when(mapper.findRowById(QUESTION_ID)).thenReturn(row(null));

    assertThatThrownBy(() -> service.delete(JOB_ID, QUESTION_ID, POSTER_ID))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.FORBIDDEN));

    verify(mapper, never()).deleteUnanswered(any());
  }

  @Test
  @DisplayName("[JOB-06] 읽을 때 답변이 없던 내 문의라도 조건부 DELETE가 0행이면(경쟁한 답변) 409 INVALID_STATE다")
  void deleteRacingAnswerIsInvalidState() {
    when(mapper.findRowById(QUESTION_ID)).thenReturn(row(null));
    when(mapper.deleteUnanswered(QUESTION_ID)).thenReturn(0);

    assertThatThrownBy(() -> service.delete(JOB_ID, QUESTION_ID, ASKER_ID))
        .isInstanceOfSatisfying(
            BusinessException.class,
            e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.INVALID_STATE));
  }

  @Test
  @DisplayName("[JOB-06] 관리자 삭제에서 읽은 문의라도 DELETE가 0행이면(경쟁한 삭제) 404 NOT_FOUND다")
  void adminDeleteRacingDeleteIsNotFound() {
    when(mapper.findRowById(QUESTION_ID)).thenReturn(row("네, 공터에 주차할 수 있습니다."));
    when(mapper.delete(QUESTION_ID)).thenReturn(0);

    assertThatThrownBy(() -> service.deleteByAdmin(JOB_ID, QUESTION_ID))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.NOT_FOUND));
  }

  @Test
  @DisplayName(
      "[JOB-07] 첫 답변은 주입한 Clock의 초 단위 시각으로 answer IS NULL 조건 UPDATE만 하고 덮어쓰기 UPDATE는 하지 않는다")
  void firstAnswerRecordsClockTime() {
    givenViewableJob(POSTER_ID);
    when(mapper.findRowById(QUESTION_ID)).thenReturn(row(null), row(ANSWER));
    when(mapper.answerIfUnanswered(QUESTION_ID, ANSWER, NOW)).thenReturn(1);

    JobQuestionItem item =
        service.answer(JOB_ID, QUESTION_ID, POSTER_ID, new JobAnswerRequest(ANSWER));

    verify(mapper).answerIfUnanswered(QUESTION_ID, ANSWER, NOW);
    verify(mapper, never()).overwriteAnswer(any(), any(), any());
    assertThat(item.answer()).isEqualTo(ANSWER);
    assertThat(item.deletable()).isFalse();
  }

  @Test
  @DisplayName("[JOB-07] 구인자 본인의 답변은 공고 조회 가능 여부(requireViewable)를 보지 않는다")
  void posterAnswerSkipsViewableCheck() {
    givenViewableJob(POSTER_ID);
    when(mapper.findRowById(QUESTION_ID)).thenReturn(row(null), row(ANSWER));
    when(mapper.answerIfUnanswered(QUESTION_ID, ANSWER, NOW)).thenReturn(1);

    service.answer(JOB_ID, QUESTION_ID, POSTER_ID, new JobAnswerRequest(ANSWER));

    verify(jobService, never()).requireViewable(any(), any());
  }

  @Test
  @DisplayName("[JOB-07] 조회할 수 있는 공고의 구인자가 아닌 회원이 답변하면 403 FORBIDDEN이고 UPDATE하지 않는다")
  void answerByNonPosterIsForbidden() {
    givenViewableJob(ASKER_ID);

    assertThatThrownBy(
            () -> service.answer(JOB_ID, QUESTION_ID, ASKER_ID, new JobAnswerRequest(ANSWER)))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.FORBIDDEN));

    verify(mapper, never()).answerIfUnanswered(any(), any(), any());
    verify(mapper, never()).overwriteAnswer(any(), any(), any());
  }

  @Test
  @DisplayName("[JOB-07] 읽은 문의라도 조건 UPDATE와 덮어쓰기 UPDATE가 모두 0행이면(경쟁한 삭제) 404 NOT_FOUND다")
  void answerRacingDeleteIsNotFound() {
    givenViewableJob(POSTER_ID);
    when(mapper.findRowById(QUESTION_ID)).thenReturn(row(null));
    when(mapper.answerIfUnanswered(QUESTION_ID, ANSWER, NOW)).thenReturn(0);
    when(mapper.overwriteAnswer(QUESTION_ID, ANSWER, NOW)).thenReturn(0);

    assertThatThrownBy(
            () -> service.answer(JOB_ID, QUESTION_ID, POSTER_ID, new JobAnswerRequest(ANSWER)))
        .isInstanceOfSatisfying(
            BusinessException.class, e -> assertThat(e.errorCode()).isEqualTo(ErrorCode.NOT_FOUND));
  }

  private void givenViewableJob(long viewerId) {
    when(jobMapper.findViewRow(JOB_ID))
        .thenReturn(
            new JobViewRow(
                JOB_ID,
                POSTER_ID,
                JobStatus.CLOSED,
                FIRST_WORK_DATE,
                FIRST_WORK_DATE,
                MemberStatus.ACTIVE,
                null));
    when(jobService.requireViewable(JOB_ID, new Viewer(viewerId, false)))
        .thenReturn(
            new JobView(JOB_ID, POSTER_ID, JobStatus.CLOSED, FIRST_WORK_DATE, FIRST_WORK_DATE));
  }

  private void givenOpenJob() {
    JobPost post = mock(JobPost.class);
    when(post.getId()).thenReturn(JOB_ID);
    when(post.getPosterId()).thenReturn(POSTER_ID);
    when(post.getStatus()).thenReturn(JobStatus.OPEN);
    when(jobService.lockForShare(JOB_ID)).thenReturn(post);
    when(jobService.requireViewable(JOB_ID, new Viewer(ASKER_ID, false)))
        .thenReturn(
            new JobView(JOB_ID, POSTER_ID, JobStatus.OPEN, FIRST_WORK_DATE, FIRST_WORK_DATE));
  }

  private void givenMembers() {
    when(memberService.lockForShare(any(), any()))
        .thenAnswer(
            MemberLockAnswer.lockedAs(
                new MemberLock(POSTER_ID, MemberType.USER, MemberStatus.ACTIVE),
                new MemberLock(ASKER_ID, MemberType.USER, MemberStatus.ACTIVE)));
  }

  private static JobQuestionRow row(String answer) {
    return new JobQuestionRow(
        QUESTION_ID,
        JOB_ID,
        ASKER_ID,
        "김농부",
        MemberStatus.ACTIVE,
        "박구인",
        "주차할 곳이 있나요?",
        answer,
        answer == null ? null : NOW,
        NOW);
  }
}
