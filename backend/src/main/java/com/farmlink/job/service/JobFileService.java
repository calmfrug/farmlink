package com.farmlink.job.service;

import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.common.file.FileStorage;
import com.farmlink.common.file.ValidatedFile;
import com.farmlink.job.dto.JobFileItem;
import java.util.concurrent.Semaphore;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Service
public class JobFileService {

  private static final int MAX_CONCURRENT_UPLOADS = 20;

  private final JobService jobService;
  private final FileStorage fileStorage;
  private final Semaphore uploadPermits = new Semaphore(MAX_CONCURRENT_UPLOADS);

  public JobFileService(JobService jobService, FileStorage fileStorage) {
    this.jobService = jobService;
    this.fileStorage = fileStorage;
  }

  public JobFileItem addFile(Long jobId, Long posterId, MultipartFile file) {
    jobService.precheckAddFile(jobId, posterId);
    if (!uploadPermits.tryAcquire()) {
      throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
    }
    try {
      ValidatedFile validated = fileStorage.validate(file);
      return jobService.addFile(jobId, posterId, validated);
    } finally {
      uploadPermits.release();
    }
  }
}
