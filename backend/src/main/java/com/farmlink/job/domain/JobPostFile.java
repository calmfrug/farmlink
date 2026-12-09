package com.farmlink.job.domain;

import com.farmlink.common.file.StoredFile;
import java.time.LocalDateTime;

public class JobPostFile {

  private Long id;
  private Long jobPostId;
  private String originalName;
  private String storedName;
  private String contentType;
  private long sizeBytes;
  private LocalDateTime createdAt;

  public JobPostFile() {}

  public static JobPostFile of(Long jobPostId, StoredFile stored, LocalDateTime now) {
    JobPostFile file = new JobPostFile();
    file.jobPostId = jobPostId;
    file.originalName = stored.originalName();
    file.storedName = stored.storedName();
    file.contentType = stored.contentType();
    file.sizeBytes = stored.sizeBytes();
    file.createdAt = now;
    return file;
  }

  public Long getId() {
    return id;
  }

  public Long getJobPostId() {
    return jobPostId;
  }

  public String getOriginalName() {
    return originalName;
  }

  public String getStoredName() {
    return storedName;
  }

  public String getContentType() {
    return contentType;
  }

  public long getSizeBytes() {
    return sizeBytes;
  }

  public LocalDateTime getCreatedAt() {
    return createdAt;
  }
}
