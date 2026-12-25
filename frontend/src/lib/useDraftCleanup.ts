import { useEffect } from 'react';
import { DRAFT_KEPT_MS, removeDrafts } from './draft';

export function useDraftCleanup(memberId: number | null): void {
  useEffect(() => {
    const removeExpired = () => removeDrafts(() => true);
    removeExpired();
    const timer = setTimeout(removeExpired, DRAFT_KEPT_MS);
    return () => clearTimeout(timer);
  }, []);

  useEffect(() => {
    if (memberId !== null) {
      removeDrafts((draft) => draft.memberId === memberId);
    }
  }, [memberId]);
}
