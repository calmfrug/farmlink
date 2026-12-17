import { useQueryClient } from '@tanstack/react-query';
import { useEffect } from 'react';
import { pushDeviceQueryKey } from '../api/hooks/usePushSettings';
import { useAuth } from '../auth/useAuth';
import { releaseOtherMemberSubscription } from './push';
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

export function usePushSubscriptionOwnerCleanup() {
  const auth = useAuth();
  const client = useQueryClient();
  const memberId = auth.status === 'member' && auth.me.id !== undefined ? auth.me.id : null;
  useEffect(() => {
    if (memberId === null) {
      return;
    }
    let active = true;
    void releaseOtherMemberSubscription(memberId, () => active).then((attempted) => {
      if (attempted && active) {
        return client.invalidateQueries({ queryKey: pushDeviceQueryKey }).catch(() => undefined);
      }
      return undefined;
    });
    return () => {
      active = false;
    };
  }, [memberId, client]);
}
