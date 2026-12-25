import { useEffect } from 'react';
import { msToNextExpiry, removeDrafts } from './draft';

export function useDraftCleanup(memberId: number | null): void {
  useEffect(() => {
    let timer: ReturnType<typeof setTimeout> | undefined;
    const removeExpired = () => {
      removeDrafts(() => true);
      const left = msToNextExpiry();
      if (left !== null) {
        timer = setTimeout(removeExpired, left);
      }
    };
    removeExpired();
    return () => clearTimeout(timer);
  }, [memberId]);

  useEffect(() => {
    if (memberId !== null) {
      removeDrafts((draft) => draft.memberId === memberId);
    }
  }, [memberId]);
}
