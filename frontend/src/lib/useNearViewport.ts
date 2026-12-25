import { useCallback, useState, type RefCallback } from 'react';

const NEAR_MARGIN = '300px 0px';

export function useNearViewport(): [RefCallback<HTMLElement>, boolean] {
  const [near, setNear] = useState(() => !('IntersectionObserver' in window));
  const ref = useCallback(
    (element: HTMLElement | null) => {
      if (element === null || near) {
        return;
      }
      const observer = new IntersectionObserver(
        (entries) => {
          if (entries.some((entry) => entry.isIntersecting)) {
            setNear(true);
          }
        },
        { rootMargin: NEAR_MARGIN },
      );
      observer.observe(element);
      return () => observer.disconnect();
    },
    [near],
  );
  return [ref, near];
}
