import { useQueryClient } from '@tanstack/react-query';
import { useEffect } from 'react';
import { useNavigate } from 'react-router-dom';

type OpenNotificationMessage = {
  type: 'open-notification';
  url: string;
};

function openNotificationOf(data: unknown): OpenNotificationMessage | null {
  if (typeof data !== 'object' || data === null) {
    return null;
  }
  if (!('type' in data) || data.type !== 'open-notification') {
    return null;
  }
  if (!('url' in data) || typeof data.url !== 'string') {
    return null;
  }
  return { type: 'open-notification', url: data.url };
}

export function useNotificationOpen(): void {
  const navigate = useNavigate();
  const client = useQueryClient();
  useEffect(() => {
    if (!('serviceWorker' in navigator)) {
      return;
    }
    const container = navigator.serviceWorker;
    function onMessage(event: MessageEvent): void {
      const message = openNotificationOf(event.data);
      if (message === null) {
        return;
      }
      const port = event.ports[0];
      if (port !== undefined) {
        port.postMessage({ ok: true });
      }
      void navigate(message.url);
      void client.invalidateQueries({ queryKey: ['notifications'] });
    }
    container.addEventListener('message', onMessage);
    return () => container.removeEventListener('message', onMessage);
  }, [navigate, client]);
}
