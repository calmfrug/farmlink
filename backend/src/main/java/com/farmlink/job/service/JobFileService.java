package com.farmlink.job.service;

import com.farmlink.common.file.FileStorage;
import com.farmlink.common.file.ValidatedFile;
import com.farmlink.job.dto.JobFileItem;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Service
public class JobFileService {

  private final JobService jobService;
  private final FileStorage fileStorage;

  public JobFileService(JobService jobService, FileStorage fileStorage) {
    this.jobService = jobService;
    this.fileStorage = fileStorage;
  }

  public JobFileItem addFile(Long jobId, Long posterId, MultipartFile file) {
    jobService.precheckAddFile(jobId, posterId);
    ValidatedFile validated = fileStorage.validate(file);
    return jobService.addFile(jobId, posterId, validated);
  }
}
