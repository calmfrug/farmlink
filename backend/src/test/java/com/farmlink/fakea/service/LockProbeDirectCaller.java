package com.farmlink.fakea.service;

import com.farmlink.fakea.mapper.FakeLockMapper;
import com.farmlink.support.LockProbe;

public class LockProbeDirectCaller {

  void call(FakeLockMapper mapper, LockProbe probe) {
    mapper.findByIdForUpdate(1L);
    probe.assertExclusive("job_post", 1L);
  }
}
