package com.farmlink.support;

import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.member.domain.MemberLock;
import com.farmlink.member.domain.MemberStatus;
import java.util.List;
import org.mockito.stubbing.Answer;

public final class MemberLockAnswer {

  private MemberLockAnswer() {}

  public static Answer<List<MemberLock>> lockedAs(MemberLock... locks) {
    List<MemberLock> result = List.of(locks);
    return invocation -> {
      Long activeId = invocation.getArgument(1);
      boolean active =
          result.stream()
              .anyMatch(l -> l.id().equals(activeId) && l.status() == MemberStatus.ACTIVE);
      if (!active) {
        throw new BusinessException(ErrorCode.INVALID_STATE);
      }
      return result;
    };
  }
}
