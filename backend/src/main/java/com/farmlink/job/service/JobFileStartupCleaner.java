package com.farmlink.job.service;

import com.farmlink.common.file.FileStorage;
import com.farmlink.job.mapper.JobMapper;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.stereotype.Service;

@Service
public class JobFileStartupCleaner implements SmartInitializingSingleton {

  private static final Logger log = LoggerFactory.getLogger(JobFileStartupCleaner.class);
  private static final int LOOKUP_BATCH_SIZE = 500;
  private static final Duration UNCHANGED_WINDOW = Duration.ofHours(1);

  private final FileStorage fileStorage;
  private final JobMapper jobMapper;
  private final Clock clock;

  public JobFileStartupCleaner(FileStorage fileStorage, JobMapper jobMapper, Clock clock) {
    this.fileStorage = fileStorage;
    this.jobMapper = jobMapper;
    this.clock = clock;
  }

  @Override
  public void afterSingletonsInstantiated() {
    Instant cutoff = clock.instant().minus(UNCHANGED_WINDOW);
    List<String> storedNames;
    try {
      storedNames = fileStorage.storedNamesUnchangedSince(cutoff);
    } catch (RuntimeException e) {
      log.error("업로드 디렉터리의 사진 파일 목록을 읽지 못했습니다.", e);
      return;
    }
    if (storedNames.isEmpty()) {
      return;
    }
    Set<String> existingNames = new HashSet<>();
    try {
      for (int start = 0; start < storedNames.size(); start += LOOKUP_BATCH_SIZE) {
        int end = Math.min(start + LOOKUP_BATCH_SIZE, storedNames.size());
        existingNames.addAll(jobMapper.findExistingStoredNames(storedNames.subList(start, end)));
      }
    } catch (RuntimeException e) {
      log.error("저장된 사진 행을 조회하지 못했습니다.", e);
      return;
    }
    if (existingNames.isEmpty()) {
      log.warn("행이 있는 사진이 하나도 없어 남은 사진을 옮기지 않습니다. fileCount={}", storedNames.size());
      return;
    }
    int moved = 0;
    for (String storedName : storedNames) {
      if (existingNames.contains(storedName)) {
        continue;
      }
      try {
        fileStorage.quarantine(storedName);
        moved++;
      } catch (RuntimeException e) {
        log.warn("남은 사진 파일을 옮기지 못했습니다. storedName={}", storedName, e);
      }
    }
    log.info("행이 없는 남은 사진 파일을 orphaned/로 옮겼습니다. moved={}", moved);
  }
}
