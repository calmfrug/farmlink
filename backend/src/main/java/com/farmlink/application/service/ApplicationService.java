package com.farmlink.application.service;

import com.farmlink.application.domain.JobApplication;
import com.farmlink.application.dto.ApplicationItem;
import com.farmlink.application.mapper.ApplicationMapper;
import com.farmlink.common.block.MemberBlockPolicy;
import com.farmlink.common.block.NoMemberBlockPolicy;
import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.job.domain.JobPost;
import com.farmlink.job.domain.JobStatus;
import com.farmlink.job.dto.Viewer;
import com.farmlink.job.service.JobService;
import com.farmlink.member.domain.MemberLock;
import com.farmlink.member.domain.MemberStatus;
import com.farmlink.member.service.MemberService;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ApplicationService {

  private final ApplicationMapper mapper;
  private final JobService jobService;
  private final MemberService memberService;
  private final MemberBlockPolicy blockPolicy;
  private final ApplicationItemConverter converter;
  private final Clock clock;

  public ApplicationService(
      ApplicationMapper mapper,
      JobService jobService,
      MemberService memberService,
      ObjectProvider<MemberBlockPolicy> blockPolicy,
      ApplicationItemConverter converter,
      Clock clock) {
    this.mapper = mapper;
    this.jobService = jobService;
    this.memberService = memberService;
    this.blockPolicy = blockPolicy.getIfAvailable(NoMemberBlockPolicy::new);
    this.converter = converter;
    this.clock = clock;
  }

  @Transactional
  public ApplicationItem apply(Long jobId, Long workerId) {
    JobPost job = jobService.lockForUpdate(jobId);
    List<MemberLock> locks = memberService.lockForShare(List.of(workerId, job.getPosterId()));
    jobService.requireViewable(jobId, new Viewer(workerId, false));
    requireActive(workerId, locks);
    if (workerId.equals(job.getPosterId())) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    if (job.getStatus() != JobStatus.OPEN) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    if (!now.toLocalDate().isBefore(job.getFirstWorkDate())) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    if (blockPolicy.isBlocked(workerId, job.getPosterId())) {
      throw new BusinessException(ErrorCode.BLOCKED);
    }
    if (mapper.existsActive(jobId, workerId)) {
      throw new BusinessException(ErrorCode.DUPLICATE);
    }
    if (mapper.existsRejected(jobId, workerId)) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
    JobApplication application = JobApplication.apply(jobId, workerId, now);
    mapper.insert(application);
    return converter.toItem(application, job);
  }

  private static void requireActive(Long memberId, List<MemberLock> locks) {
    boolean active =
        locks.stream().anyMatch(l -> l.id().equals(memberId) && l.status() == MemberStatus.ACTIVE);
    if (!active) {
      throw new BusinessException(ErrorCode.INVALID_STATE);
    }
  }
}
