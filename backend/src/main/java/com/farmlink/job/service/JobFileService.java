package com.farmlink.job.service;

import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.common.file.FileStorage;
import com.farmlink.common.file.ValidatedFile;
import com.farmlink.job.dto.JobFileItem;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Service
public class JobFileService {

  private static final int MAX_CONCURRENT_UPLOADS = 20;
  private static final int MAX_CONCURRENT_UPLOADS_PER_MEMBER = 2;

  private final JobService jobService;
  private final FileStorage fileStorage;
  private final Semaphore uploadPermits = new Semaphore(MAX_CONCURRENT_UPLOADS);
  private final ConcurrentHashMap<Long, Integer> memberUploads = new ConcurrentHashMap<>();

  public JobFileService(JobService jobService, FileStorage fileStorage) {
    this.jobService = jobService;
    this.fileStorage = fileStorage;
  }

  public JobFileItem addFile(Long jobId, Long posterId, MultipartFile file) {
    jobService.precheckAddFile(jobId, posterId);
    jobService.requirePhotoQuota(posterId, file.getSize());
    acquireMemberSlot(posterId);
    try {
      if (fileStorage.lowOnSpace() || !uploadPermits.tryAcquire()) {
        throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
      }
      try {
        ValidatedFile validated = fileStorage.validate(file);
        return jobService.addFile(jobId, posterId, validated);
      } finally {
        uploadPermits.release();
      }
    } finally {
      releaseMemberSlot(posterId);
    }
  }

  private void acquireMemberSlot(Long memberId) {
    memberUploads.compute(
        memberId,
        (id, count) -> {
          int current = count == null ? 0 : count;
          if (current >= MAX_CONCURRENT_UPLOADS_PER_MEMBER) {
            throw new BusinessException(ErrorCode.TOO_MANY_UPLOADS);
          }
          return current + 1;
        });
  }

  private void releaseMemberSlot(Long memberId) {
    memberUploads.computeIfPresent(memberId, (id, count) -> count <= 1 ? null : count - 1);
  }
}
