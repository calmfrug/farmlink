package com.farmlink.fakea.service;

import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.mockito.InOrder;

public class ServiceRecordingTimeMultilineMockCaller {

  private final Clock clock = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC);

  void call() {
    ServiceRecordingTime serviceRecordingTimeMockWithAVeryLongNameSoThatEveryChainWrapsAcrossLines =
        mock(ServiceRecordingTime.class);
    verify(serviceRecordingTimeMockWithAVeryLongNameSoThatEveryChainWrapsAcrossLines, never())
        .record();
    InOrder order =
        inOrder(serviceRecordingTimeMockWithAVeryLongNameSoThatEveryChainWrapsAcrossLines);
    order
        .verify(serviceRecordingTimeMockWithAVeryLongNameSoThatEveryChainWrapsAcrossLines)
        .record();
  }
}
