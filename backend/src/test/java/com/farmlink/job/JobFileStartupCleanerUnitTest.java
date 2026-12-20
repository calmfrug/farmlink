package com.farmlink.job;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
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
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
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
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

class JobFileStartupCleanerUnitTest {

  private static final Clock CLOCK =
      Clock.fixed(Instant.parse("2031-04-01T00:00:00Z"), ZoneId.of("UTC"));
  private static final Instant CUTOFF = Instant.parse("2031-03-31T23:00:00Z");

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
  @DisplayName("[JOB-02] 500개를 넘는 저장 이름은 500개씩 나눠 조회하고 뒤 묶음에 행이 있는 사진은 옮기지 않는다")
  void looksUpStoredNamesInChunksOf500() {
    List<String> names = new ArrayList<>();
    for (int i = 0; i < 501; i++) {
      names.add(UUID.randomUUID().toString());
    }
    String existingInSecondChunk = names.get(500);
    FileStorage fileStorage = mock(FileStorage.class);
    JobMapper mapper = mock(JobMapper.class);
    when(fileStorage.storedNamesUnchangedSince(any(Instant.class))).thenReturn(names);
    when(mapper.findExistingStoredNames(anyCollection()))
        .thenAnswer(invocation -> {
          Collection<String> chunk = invocation.getArgument(0);
          return chunk.contains(existingInSecondChunk) ? List.of(existingInSecondChunk) : List.of();
        });
    JobFileStartupCleaner cleaner = new JobFileStartupCleaner(fileStorage, mapper, CLOCK);

    cleaner.afterSingletonsInstantiated();

    ArgumentCaptor<Collection<String>> chunks = ArgumentCaptor.forClass(Collection.class);
    verify(mapper, times(2)).findExistingStoredNames(chunks.capture());
    List<Collection<String>> captured = chunks.getAllValues();
    assertThat(captured.get(0)).hasSize(500);
    assertThat(captured.get(1)).containsExactly(existingInSecondChunk);
    verify(fileStorage, never()).quarantine(existingInSecondChunk);
    verify(fileStorage, times(500)).quarantine(anyString());
  }

  @Test
  @DisplayName("[JOB-02] 둘째 묶음 조회가 실패하면 예외를 밖으로 내지 않고 아무것도 옮기지 않으며 ERROR를 한 번 남긴다")
  void partialLookupFailureLogsErrorAndMovesNothing() {
    List<String> names = new ArrayList<>();
    for (int i = 0; i < 501; i++) {
      names.add(UUID.randomUUID().toString());
    }
    String existingInFirstChunk = names.get(1);
    FileStorage fileStorage = mock(FileStorage.class);
    JobMapper mapper = mock(JobMapper.class);
    when(fileStorage.storedNamesUnchangedSince(any(Instant.class))).thenReturn(names);
    when(mapper.findExistingStoredNames(anyCollection()))
        .thenAnswer(invocation -> {
          Collection<String> chunk = invocation.getArgument(0);
          if (chunk.contains(names.get(0))) {
            return List.of(existingInFirstChunk);
          }
          throw new IllegalStateException("조회 실패");
        });
    JobFileStartupCleaner cleaner = new JobFileStartupCleaner(fileStorage, mapper, CLOCK);

    assertThatCode(cleaner::afterSingletonsInstantiated).doesNotThrowAnyException();

    verify(fileStorage, never()).quarantine(anyString());
    assertThat(cleanerErrors()).hasSize(1);
  }

  @Test
  @DisplayName("[JOB-02] storedNames가 [행 있음, 옮기기 실패, 행 없음]이어도 옮기기 실패 뒤 마지막 이름까지 옮긴다")
  void continuesMovingAfterFailureInGivenOrder() {
    String existing = "00000000-0000-0000-0000-000000000001";
    String failing = "00000000-0000-0000-0000-000000000002";
    String stale = "00000000-0000-0000-0000-000000000003";
    FileStorage fileStorage = mock(FileStorage.class);
    JobMapper mapper = mock(JobMapper.class);
    when(fileStorage.storedNamesUnchangedSince(any(Instant.class)))
        .thenReturn(List.of(existing, failing, stale));
    when(mapper.findExistingStoredNames(anyCollection())).thenReturn(List.of(existing));
    doThrow(new IllegalStateException("이동 실패")).when(fileStorage).quarantine(failing);
    JobFileStartupCleaner cleaner = new JobFileStartupCleaner(fileStorage, mapper, CLOCK);

    cleaner.afterSingletonsInstantiated();

    verify(fileStorage, never()).quarantine(existing);
    verify(fileStorage).quarantine(failing);
    verify(fileStorage).quarantine(stale);
  }

  @Test
  @DisplayName("[JOB-02] 정리는 지금보다 1시간 앞을 기준 시각으로 남은 사진을 찾는다")
  void usesCutoffOneHourBeforeNow() {
    FileStorage fileStorage = mock(FileStorage.class);
    JobMapper mapper = mock(JobMapper.class);
    when(fileStorage.storedNamesUnchangedSince(CUTOFF)).thenReturn(List.of());
    JobFileStartupCleaner cleaner = new JobFileStartupCleaner(fileStorage, mapper, CLOCK);

    cleaner.afterSingletonsInstantiated();

    verify(fileStorage).storedNamesUnchangedSince(CUTOFF);
  }

  @Test
  @DisplayName("[JOB-02] 스프링 컨텍스트가 뜨는 동안 남은 사진 정리가 한 번 돈다")
  void runsOnceWhileContextRefreshes() {
    FileStorage fileStorage = mock(FileStorage.class);
    JobMapper mapper = mock(JobMapper.class);
    when(fileStorage.storedNamesUnchangedSince(any(Instant.class))).thenReturn(List.of());

    try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
      context.registerBean(
          JobFileStartupCleaner.class, () -> new JobFileStartupCleaner(fileStorage, mapper, CLOCK));
      context.refresh();
    }

    verify(fileStorage, times(1)).storedNamesUnchangedSince(any(Instant.class));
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
