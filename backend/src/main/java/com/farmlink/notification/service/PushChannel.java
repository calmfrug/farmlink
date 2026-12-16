package com.farmlink.notification.service;

import com.farmlink.notification.domain.PushMessage;
import com.farmlink.notification.domain.PushResult;
import com.farmlink.notification.domain.PushTarget;

public interface PushChannel {

  PushResult send(PushTarget target, PushMessage message);
}
