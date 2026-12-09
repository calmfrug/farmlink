package com.farmlink.fakea.service;

import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

public class ServiceRecordingTimeMockOnlyCaller {

  private final Clock clock = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC);

  void call() {
    ServiceRecordingTime service = mock(ServiceRecordingTime.class);
    when(service.record()).thenReturn(LocalDateTime.now(clock));
    given(service.record()).willReturn(LocalDateTime.now(clock));
    verify(service, never()).record();
    doReturn(LocalDateTime.now(clock)).when(service).record();
    inOrder(service).verify(service).record();
  }
}
