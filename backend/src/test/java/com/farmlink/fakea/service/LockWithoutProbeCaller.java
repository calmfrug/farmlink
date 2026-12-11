package com.farmlink.fakea.service;

import static org.mockito.Mockito.verify;

import com.farmlink.fakea.mapper.FakeLockMapper;
import com.farmlink.support.LockProbe;

public class LockWithoutProbeCaller {

  void callWithoutProbe(FakeLockMapper mapper) {
    mapper.findByIdForUpdate(1L);
  }

  void probeOnlyVerifiesMock(FakeLockMapper mapper, LockProbe probe) {
    verify(mapper).findByIdForShare(1L);
    probe.assertShared("job_post", 1L);
  }
}
