import { useEffect } from 'react';
import { useAuth } from '../auth/useAuth';
import { pushSupport } from './pushSupport';

export function useServiceWorker() {
  const auth = useAuth();
  const isUser = auth.status === 'member' && auth.me.memberType === 'USER';
  useEffect(() => {
    if (!isUser || !pushSupport()) {
      return;
    }
    void navigator.serviceWorker.register('/sw.js').catch(() => undefined);
  }, [isUser]);
}
