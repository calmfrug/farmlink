import { useAnnounce } from '@astryxdesign/core/hooks';
import { onlineManager } from '@tanstack/react-query';
import { useEffect, useSyncExternalStore } from 'react';

const OFFLINE = '인터넷 연결이 끊겼어요. 다시 연결되면 이어서 불러와요.';

const subscribe = (onChange: () => void) => onlineManager.subscribe(onChange);

export function OfflineNotice() {
  const announce = useAnnounce();
  const online = useSyncExternalStore(subscribe, () => onlineManager.isOnline());
  useEffect(() => {
    if (!online) {
      announce(OFFLINE);
    }
  }, [announce, online]);
  return online ? null : (
    <div className="offline-notice">
      <p className="page-in">{OFFLINE}</p>
    </div>
  );
}
