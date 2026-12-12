package com.farmlink.job.service;

import com.farmlink.common.block.MemberBlockPolicy;
import com.farmlink.common.block.NoMemberBlockPolicy;
import com.farmlink.common.dto.PageRequest;
import com.farmlink.common.dto.PageResponse;
import com.farmlink.job.dto.JobQuestionItem;
import com.farmlink.job.dto.JobQuestionRequest;
import com.farmlink.job.dto.Viewer;
import com.farmlink.job.mapper.JobQuestionMapper;
import com.farmlink.member.service.MemberService;
import java.time.Clock;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

@Service
public class JobQuestionService {

  private final JobQuestionMapper mapper;
  private final JobService jobService;
  private final MemberService memberService;
  private final MemberBlockPolicy blockPolicy;
  private final Clock clock;

  public JobQuestionService(
      JobQuestionMapper mapper,
      JobService jobService,
      MemberService memberService,
      ObjectProvider<MemberBlockPolicy> blockPolicy,
      Clock clock) {
    this.mapper = mapper;
    this.jobService = jobService;
    this.memberService = memberService;
    this.blockPolicy = blockPolicy.getIfAvailable(NoMemberBlockPolicy::new);
    this.clock = clock;
  }

  public PageResponse<JobQuestionItem> list(Long jobId, Viewer viewer, PageRequest page) {
    throw new UnsupportedOperationException();
  }

  public JobQuestionItem create(Long jobId, Long askerId, JobQuestionRequest request) {
    throw new UnsupportedOperationException();
  }

  public void delete(Long jobId, Long questionId, Long askerId) {
    throw new UnsupportedOperationException();
  }

  public void deleteByAdmin(Long jobId, Long questionId) {
    throw new UnsupportedOperationException();
  }
}
