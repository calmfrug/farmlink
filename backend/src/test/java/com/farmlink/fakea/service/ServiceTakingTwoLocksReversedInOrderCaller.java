package com.farmlink.fakea.service;

import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;

import com.farmlink.job.service.JobService;
import com.farmlink.member.service.MemberService;
import java.util.List;
import org.mockito.InOrder;

public class ServiceTakingTwoLocksReversedInOrderCaller {

  void reversed() {
    JobService jobs = mock(JobService.class);
    MemberService members = mock(MemberService.class);
    InOrder order = inOrder(jobs, members);
    order.verify(members).lockForShare(List.of(1L));
    order.verify(jobs).lockForUpdate(1L);
  }

  void ordered() {
    JobService jobs = mock(JobService.class);
    MemberService members = mock(MemberService.class);
    InOrder order = inOrder(jobs, members);
    order.verify(jobs).lockForUpdate(1L);
    order.verify(members).lockForShare(List.of(1L));
  }
}
