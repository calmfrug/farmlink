package com.farmlink.job;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.farmlink.common.file.FileStorage;
import com.farmlink.job.mapper.JobMapper;
import com.farmlink.job.service.JobFileStartupCleaner;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;

class JobFileStartupCleanerUnitTest {

  private final ListAppender<ILoggingEvent> logs = new ListAppender<>();

  @BeforeEach
  void setUp() {
    logs.start();
    rootLogger().addAppender(logs);
  }

  @AfterEach
  void tearDown() {
    rootLogger().detachAppender(logs);
  }

  @Test
  @DisplayName("[JOB-02] 500개를 넘는 저장 이름은 500개씩 나눠 조회하고 뒤 묶음에 행이 있는 사진은 지우지 않는다")
  void looksUpStoredNamesInChunksOf500() {
    List<String> names = new ArrayList<>();
    for (int i = 0; i < 501; i++) {
      names.add(UUID.randomUUID().toString());
    }
    String existingInSecondChunk = names.get(500);
    FileStorage fileStorage = mock(FileStorage.class);
    JobMapper mapper = mock(JobMapper.class);
    when(fileStorage.storedNames()).thenReturn(names);
    when(mapper.findExistingStoredNames(anyCollection()))
        .thenAnswer(invocation -> {
          Collection<String> chunk = invocation.getArgument(0);
          return chunk.contains(existingInSecondChunk) ? List.of(existingInSecondChunk) : List.of();
        });
    JobFileStartupCleaner cleaner = new JobFileStartupCleaner(fileStorage, mapper);

    cleaner.afterSingletonsInstantiated();

    ArgumentCaptor<Collection<String>> chunks = ArgumentCaptor.forClass(Collection.class);
    verify(mapper, times(2)).findExistingStoredNames(chunks.capture());
    List<Collection<String>> captured = chunks.getAllValues();
    assertThat(captured.get(0)).hasSize(500);
    assertThat(captured.get(1)).containsExactly(existingInSecondChunk);
    verify(fileStorage, never()).delete(existingInSecondChunk);
    verify(fileStorage, times(500)).delete(anyString());
  }

  @Test
  @DisplayName("[JOB-02] 둘째 묶음 조회가 실패하면 예외를 밖으로 내지 않고 아무것도 지우지 않으며 ERROR를 한 번 남긴다")
  void partialLookupFailureLogsErrorAndDeletesNothing() {
    List<String> names = new ArrayList<>();
    for (int i = 0; i < 501; i++) {
      names.add(UUID.randomUUID().toString());
    }
    String existingInFirstChunk = names.get(1);
    FileStorage fileStorage = mock(FileStorage.class);
    JobMapper mapper = mock(JobMapper.class);
    when(fileStorage.storedNames()).thenReturn(names);
    when(mapper.findExistingStoredNames(anyCollection()))
        .thenAnswer(invocation -> {
          Collection<String> chunk = invocation.getArgument(0);
          if (chunk.contains(names.get(0))) {
            return List.of(existingInFirstChunk);
          }
          throw new IllegalStateException("조회 실패");
        });
    JobFileStartupCleaner cleaner = new JobFileStartupCleaner(fileStorage, mapper);

    assertThatCode(cleaner::afterSingletonsInstantiated).doesNotThrowAnyException();

    verify(fileStorage, never()).delete(anyString());
    assertThat(cleanerErrors()).hasSize(1);
  }

  @Test
  @DisplayName("[JOB-02] storedNames가 [행 있음, 삭제 실패, 행 없음]이어도 삭제 실패 뒤 마지막 이름까지 지운다")
  void continuesDeletingAfterFailureInGivenOrder() {
    String existing = "00000000-0000-0000-0000-000000000001";
    String failing = "00000000-0000-0000-0000-000000000002";
    String stale = "00000000-0000-0000-0000-000000000003";
    FileStorage fileStorage = mock(FileStorage.class);
    JobMapper mapper = mock(JobMapper.class);
    when(fileStorage.storedNames()).thenReturn(List.of(existing, failing, stale));
    when(mapper.findExistingStoredNames(anyCollection())).thenReturn(List.of(existing));
    doThrow(new IllegalStateException("삭제 실패")).when(fileStorage).delete(failing);
    JobFileStartupCleaner cleaner = new JobFileStartupCleaner(fileStorage, mapper);

    cleaner.afterSingletonsInstantiated();

    verify(fileStorage, never()).delete(existing);
    verify(fileStorage).delete(failing);
    verify(fileStorage).delete(stale);
  }

  private List<ILoggingEvent> cleanerErrors() {
    return logs.list.stream()
        .filter(event -> event.getLevel() == Level.ERROR)
        .filter(event -> event.getLoggerName().equals(JobFileStartupCleaner.class.getName()))
        .toList();
  }

  private Logger rootLogger() {
    return (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
  }
}
