package com.farmlink.fakea.service;

import java.time.LocalDateTime;

public interface TimeSink {

  void save(LocalDateTime at);
}
