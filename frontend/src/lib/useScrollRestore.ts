import { useLayoutEffect } from 'react';
import { NavigationType, useLocation, useNavigationType } from 'react-router-dom';

const positions = new Map<string, number>();

export function useScrollRestore(ready: boolean): void {
  const { key } = useLocation();
  const navigationType = useNavigationType();

  useLayoutEffect(() => {
    const main = document.querySelector<HTMLElement>('[role="main"]');
    if (!ready || main === null) {
      return;
    }
    const saved = positions.get(key);
    if (navigationType === NavigationType.Pop && saved !== undefined) {
      main.scrollTop = saved;
    }
    const save = () => positions.set(key, main.scrollTop);
    main.addEventListener('scroll', save, { passive: true });
    return () => main.removeEventListener('scroll', save);
  }, [key, navigationType, ready]);
}
