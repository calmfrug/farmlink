package com.farmlink.job;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.farmlink.common.file.FileStorage;
import com.farmlink.job.mapper.JobMapper;
import com.farmlink.job.service.JobFileStartupCleaner;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class JobFileStartupCleanerUnitTest {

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

    ArgumentCaptor<Collection<String>> chunks = ArgumentCaptor.captor();
    verify(mapper, times(2)).findExistingStoredNames(chunks.capture());
    List<Collection<String>> captured = chunks.getAllValues();
    assertThat(captured.get(0)).hasSize(500);
    assertThat(captured.get(1)).containsExactly(existingInSecondChunk);
    verify(fileStorage, never()).delete(existingInSecondChunk);
    verify(fileStorage, times(500)).delete(org.mockito.ArgumentMatchers.anyString());
  }
}
