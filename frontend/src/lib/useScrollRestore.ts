import { useLayoutEffect } from 'react';
import { NavigationType, useLocation, useNavigationType } from 'react-router-dom';

const positions = new Map<string, number>();

export function hasSavedScroll(key: string): boolean {
  return positions.has(key);
}

export function useScrollRestore(ready: boolean): void {
  const { key } = useLocation();
  const navigationType = useNavigationType();

  useLayoutEffect(() => {
    const main = document.querySelector<HTMLElement>('[role="main"]');
    if (!ready || main === null) {
      return;
    }
    if (navigationType === NavigationType.Pop) {
      main.scrollTop = positions.get(key) ?? 0;
    }
    const save = () => positions.set(key, main.scrollTop);
    main.addEventListener('scroll', save, { passive: true });
    return () => main.removeEventListener('scroll', save);
  }, [key, navigationType, ready]);
}
