package com.farmlink.notification.fake;

import com.farmlink.job.domain.JobStatus;

public class NotificationUsingJob {

  JobStatus status() {
    return JobStatus.OPEN;
  }
}
