package com.farmlink.fakea.service;

import com.farmlink.support.LockProbe;

public class LockProbeServiceCaller {

  void call(LockingService service, LockProbe probe) {
    service.change(1L);
    probe.assertShared("job_post", 1L);
  }
}
