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
  let navigated;
  try {
    navigated = await client.navigate(url);
  } catch {
    await globalThis.clients.openWindow(url);
    return;
  }
  if (navigated) {
    await navigated.focus();
  } else {
    await client.focus();
  }
}
