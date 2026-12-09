package com.farmlink.common.file;

import java.util.List;

public record JobFilesDeletedEvent(List<String> storedNames) {

  public JobFilesDeletedEvent {
    storedNames = List.copyOf(storedNames);
  }
}
