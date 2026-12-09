package com.farmlink.common.file;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
class JobFilesDeletedListener {

  private static final Logger log = LoggerFactory.getLogger(JobFilesDeletedListener.class);

  private final FileStorage fileStorage;

  JobFilesDeletedListener(FileStorage fileStorage) {
    this.fileStorage = fileStorage;
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  void delete(JobFilesDeletedEvent event) {
    for (String storedName : event.storedNames()) {
      try {
        fileStorage.delete(storedName);
      } catch (RuntimeException e) {
        log.warn("사진 파일을 지우지 못했습니다. storedName={}", storedName, e);
      }
    }
  }
}
