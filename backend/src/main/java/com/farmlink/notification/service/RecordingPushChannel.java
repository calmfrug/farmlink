package com.farmlink.notification.service;

import com.farmlink.notification.domain.PushMessage;
import com.farmlink.notification.domain.PushResult;
import com.farmlink.notification.domain.PushTarget;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class RecordingPushChannel implements PushChannel {

  private static final Logger log = LoggerFactory.getLogger(RecordingPushChannel.class);
  private static final int MAX_MESSAGES = 100;

  private final Deque<PushMessage> messages = new ArrayDeque<>();

  @Override
  public PushResult send(PushTarget target, PushMessage message) {
    log.info("기록 채널 푸시 tag={}", message.tag());
    synchronized (this) {
      messages.addLast(message);
      if (messages.size() > MAX_MESSAGES) {
        messages.removeFirst();
      }
    }
    return PushResult.sent();
  }

  public synchronized List<PushMessage> messages() {
    return List.copyOf(messages);
  }

  public synchronized void clear() {
    messages.clear();
  }
}
