package com.farmlink.job.service;

import com.farmlink.common.exception.BusinessException;
import com.farmlink.common.exception.ErrorCode;
import com.farmlink.common.file.FileStorage;
import com.farmlink.common.file.StoredFile;
import com.farmlink.common.file.ValidatedFile;
import com.farmlink.job.dto.JobFileItem;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.multipart.MultipartFile;

@Service
public class JobFileService {

  private static final Logger log = LoggerFactory.getLogger(JobFileService.class);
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
    jobService.precheckAddFile(jobId, posterId, file.getSize());
    acquireMemberSlot(posterId);
    try {
      if (fileStorage.lowOnSpace() || !uploadPermits.tryAcquire()) {
        throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE);
      }
      try {
        return storeAndAdd(jobId, posterId, fileStorage.validate(file));
      } finally {
        uploadPermits.release();
      }
    } finally {
      releaseMemberSlot(posterId);
    }
  }

  private JobFileItem storeAndAdd(Long jobId, Long posterId, ValidatedFile file) {
    StoredFile stored = fileStorage.store(file);
    JobFileItem item;
    try {
      item = jobService.addFile(jobId, posterId, stored);
    } catch (CannotCreateTransactionException e) {
      deleteStored(stored.storedName());
      throw e;
    }
    if (!file.hasThumbnail()) {
      log.info("썸네일 없이 저장했습니다. fileId={}", item.id());
    }
    return item;
  }

  private void deleteStored(String storedName) {
    try {
      fileStorage.delete(storedName);
    } catch (RuntimeException e) {
      log.warn("트랜잭션을 시작하지 못한 사진 파일을 지우지 못했습니다. storedName={}", storedName, e);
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
