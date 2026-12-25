package com.farmlink.job.service;

import com.farmlink.common.block.MemberBlockPolicy;
import com.farmlink.common.block.NoMemberBlockPolicy;
import com.farmlink.common.config.ClockConfig;
import com.farmlink.common.dto.PageRequest;
import com.farmlink.common.dto.PageResponse;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.common.privacy.PersonalDataMasker;
import com.farmlink.job.domain.JobPost;
import com.farmlink.job.domain.JobQuestion;
import com.farmlink.job.domain.JobQuestionRow;
import com.farmlink.job.domain.JobStatus;
import com.farmlink.job.domain.JobViewRow;
import com.farmlink.job.dto.JobAnswerRequest;
import com.farmlink.job.dto.JobInputRules;
import com.farmlink.job.dto.JobQuestionAsker;
import com.farmlink.job.dto.JobQuestionItem;
import com.farmlink.job.dto.JobQuestionRequest;
import com.farmlink.job.dto.Viewer;
import com.farmlink.job.mapper.JobMapper;
import com.farmlink.job.mapper.JobQuestionMapper;
import com.farmlink.member.domain.Member;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.service.MemberService;
import com.farmlink.notification.domain.NotificationType;
import com.farmlink.notification.service.NotificationService;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class JobQuestionService {

  private static final String QUESTION_BLOCKED = "차단 관계인 회원의 공고에는 문의할 수 없습니다.";

  private final JobQuestionMapper mapper;
  private final JobMapper jobMapper;
  private final JobService jobService;
  private final MemberService memberService;
  private final MemberBlockPolicy blockPolicy;
  private final NotificationService notificationService;
  private final Clock clock;

  public JobQuestionService(
      JobQuestionMapper mapper,
      JobMapper jobMapper,
      JobService jobService,
      MemberService memberService,
      ObjectProvider<MemberBlockPolicy> blockPolicy,
      NotificationService notificationService,
      Clock clock) {
    this.mapper = mapper;
    this.jobMapper = jobMapper;
    this.jobService = jobService;
    this.memberService = memberService;
    this.blockPolicy = blockPolicy.getIfAvailable(NoMemberBlockPolicy::new);
    this.notificationService = notificationService;
    this.clock = clock;
  }

  @Transactional(readOnly = true)
  public PageResponse<JobQuestionItem> list(Long jobId, Viewer viewer, PageRequest page) {
    jobService.requireViewable(jobId, viewer);
    List<JobQuestionItem> content =
        mapper.findByJob(jobId, page.size(), page.offset()).stream()
            .map(row -> toItem(row, viewer))
            .toList();
    return PageResponse.of(content, page, () -> mapper.countByJob(jobId));
  }

  @Transactional
  public JobQuestionItem create(Long jobId, Long askerId, JobQuestionRequest request) {
    Viewer asker = new Viewer(askerId, false);
    JobPost job = jobService.lockForShare(jobId);
    jobService.requireViewable(jobId, asker);
    Long posterId = job.getPosterId();
    memberService.lockForShare(List.of(askerId, posterId), askerId);
    if (askerId.equals(posterId) || job.getStatus() != JobStatus.OPEN) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    if (blockPolicy.isBlocked(askerId, posterId)) {
      throw new BusinessException(ErrorCode.BLOCKED, QUESTION_BLOCKED);
    }
    if (mapper.countByAsker(jobId, askerId) >= JobInputRules.QUESTIONS_PER_ASKER_MAX) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    if (mapper.countByAskerSince(askerId, now.toLocalDate().atStartOfDay())
        >= JobInputRules.QUESTIONS_PER_DAY_MAX) {
      throw new BusinessException(ErrorCode.DAILY_LIMIT);
    }
    JobQuestion question = JobQuestion.ask(jobId, askerId, request.content(), now);
    mapper.insert(question);
    notificationService.notify(
        posterId, NotificationType.QUESTION_RECEIVED, jobId, null, job.getTitle());
    return toItem(mapper.findRowById(question.getId()), asker);
  }

  @Transactional
  public JobQuestionItem answer(
      Long jobId, Long questionId, Long posterId, JobAnswerRequest request) {
    Viewer poster = new Viewer(posterId, false);
    JobViewRow job = jobMapper.findViewRow(jobId);
    if (job == null) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    if (!posterId.equals(job.posterId())) {
      jobService.requireViewable(jobId, poster);
      throw new BusinessException(ErrorCode.FORBIDDEN);
    }
    JobQuestionRow question = requireOfJob(jobId, questionId);
    LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    boolean firstAnswer = mapper.answerIfUnanswered(questionId, request.answer(), now) == 1;
    if (firstAnswer) {
      notificationService.notify(
          question.askerId(),
          NotificationType.QUESTION_ANSWERED,
          jobId,
          null,
          jobMapper.findTitle(jobId));
    } else if (mapper.overwriteAnswer(questionId, request.answer(), now) == 0) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    return toItem(mapper.findRowById(questionId), poster);
  }

  @Transactional
  public void delete(Long jobId, Long questionId, Long askerId) {
    JobQuestionRow row = requireOfJob(jobId, questionId);
    if (!askerId.equals(row.askerId())) {
      throw new BusinessException(ErrorCode.FORBIDDEN);
    }
    if (row.answer() != null || mapper.deleteUnanswered(questionId) == 0) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
  }

  @Transactional
  public void deleteByAdmin(Long jobId, Long questionId) {
    requireOfJob(jobId, questionId);
    if (mapper.delete(questionId) == 0) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
  }

  private JobQuestionRow requireOfJob(Long jobId, Long questionId) {
    JobQuestionRow row = mapper.findRowById(questionId);
    if (row == null || !row.jobPostId().equals(jobId)) {
      throw new BusinessException(ErrorCode.NOT_FOUND);
    }
    return row;
  }

  private static JobQuestionItem toItem(JobQuestionRow row, Viewer viewer) {
    String askerName =
        row.askerStatus() == MemberStatus.WITHDRAWN ? Member.WITHDRAWN_NAME : row.askerName();
    String visibleName = viewer.isAnonymous() ? PersonalDataMasker.maskName(askerName) : askerName;
    boolean deletable = !viewer.admin() && viewer.isMember(row.askerId()) && row.answer() == null;
    return new JobQuestionItem(
        row.id(),
        row.jobPostId(),
        new JobQuestionAsker(row.askerId(), visibleName),
        visibleText(row.content(), row, viewer),
        visibleText(row.answer(), row, viewer),
        toOffset(row.answeredAt()),
        toOffset(row.createdAt()),
        deletable);
  }

  private static String visibleText(String text, JobQuestionRow row, Viewer viewer) {
    return viewer.isAnonymous()
        ? PersonalDataMasker.maskText(text, row.askerName(), row.posterName())
        : text;
  }

  private static OffsetDateTime toOffset(LocalDateTime time) {
    return time == null ? null : time.atZone(ClockConfig.SERVICE_ZONE).toOffsetDateTime();
  }
}
