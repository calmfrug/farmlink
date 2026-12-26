package com.farmlink.fakea.service;

import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;

import com.farmlink.common.block.MemberBlockPolicy;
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

  void reversedInOneLine() {
    JobService jobs = mock(JobService.class);
    MemberService members = mock(MemberService.class);
    InOrder order;
    (order = inOrder(jobs, members)).verify(members).lockForShare(List.of(1L));
    order.verify(jobs).lockForUpdate(1L);
  }

  void reversedPolicy() {
    MemberBlockPolicy policy = mock(MemberBlockPolicy.class);
    MemberService members = mock(MemberService.class);
    InOrder order = inOrder(policy, members);
    order.verify(policy).isBlocked(1L, 2L);
    order.verify(members).lockForShare(List.of(1L));
  }

  void neverLocked() {
    JobService jobs = mock(JobService.class);
    MemberService members = mock(MemberService.class);
    InOrder order = inOrder(jobs, members);
    order.verify(members).lockForShare(List.of(1L));
    order.verify(jobs, never()).lockForUpdate(1L);
  }
}
