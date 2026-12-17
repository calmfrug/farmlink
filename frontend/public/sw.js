globalThis.addEventListener('push', (event) => {
  event.waitUntil(showPush(event));
});

globalThis.addEventListener('notificationclick', (event) => {
  event.waitUntil(openNotification(event));
});

function readData(event) {
  if (!event.data) {
    return {};
  }
  try {
    const value = event.data.json();
    if (typeof value !== 'object' || value === null) {
      return {};
    }
    return value;
  } catch {
    return {};
  }
}

function text(value, fallback) {
  return typeof value === 'string' && value !== '' ? value : fallback;
}

async function showPush(event) {
  const data = readData(event);
  const title = text(data.title, 'farmlink');
  const body = text(data.body, '새 알림이 있어요.');
  const url = text(data.url, '/my/notifications');
  const tag = typeof data.tag === 'string' ? data.tag : undefined;
  await globalThis.registration.showNotification(title, {
    body,
    tag,
    icon: '/icons/icon-192.png',
    data: { url },
  });
}

const OPEN_ACK_TIMEOUT_MS = 500;

async function openNotification(event) {
  const notification = event.notification;
  notification.close();
  const data =
    typeof notification.data === 'object' && notification.data !== null ? notification.data : {};
  const url = text(data.url, '/my/notifications');
  const windows = await globalThis.clients.matchAll({
    type: 'window',
    includeUncontrolled: true,
  });
  if (windows.length === 0) {
    await globalThis.clients.openWindow(url);
    return;
  }
  const client = windows[0];
  const answered = await askToOpen(client, url);
  if (answered) {
    await client.focus();
  } else {
    await globalThis.clients.openWindow(url);
  }
}

function askToOpen(client, url) {
  return new Promise((resolve) => {
    const channel = new globalThis.MessageChannel();
    let timer;
    let settled = false;
    function finish(answered) {
      if (settled) {
        return;
      }
      settled = true;
      globalThis.clearTimeout(timer);
      channel.port1.onmessage = null;
      channel.port1.close();
      channel.port2.close();
      resolve(answered);
    }
    timer = globalThis.setTimeout(() => finish(false), OPEN_ACK_TIMEOUT_MS);
    channel.port1.onmessage = () => finish(true);
    try {
      client.postMessage({ type: 'open-notification', url }, [channel.port2]);
    } catch {
      finish(false);
    }
  });
}
