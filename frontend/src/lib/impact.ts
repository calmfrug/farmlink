import { useAnimator } from '@astryxdesign/core/hooks';
import { useCallback, useEffect, useRef, type RefObject } from 'react';

export const HITSTOP_MS = 100;
export const IMPACT_SCALE = 1.12;
export const IMPACT_MS = 200;

function isMotionAllowed(): boolean {
  return (
    typeof window.matchMedia === 'function' &&
    typeof Element.prototype.animate === 'function' &&
    !window.matchMedia('(prefers-reduced-motion: reduce)').matches
  );
}

export function useHitstop(): () => Promise<void> {
  const holds = useRef(new Set<() => void>());
  useEffect(() => {
    const active = holds.current;
    return () => {
      for (const finish of [...active]) {
        finish();
      }
    };
  }, []);
  return useCallback(() => {
    if (!isMotionAllowed()) {
      return Promise.resolve();
    }
    return new Promise<void>((resolve) => {
      const finish = () => {
        clearTimeout(timer);
        holds.current.delete(finish);
        resolve();
      };
      const timer = setTimeout(finish, HITSTOP_MS);
      holds.current.add(finish);
    });
  }, []);
}

export function useImpactPulse(
  ref: RefObject<HTMLElement | null>,
  active: boolean,
  onDone: () => void,
): void {
  const animator = useAnimator(ref);
  useEffect(() => {
    if (!active) {
      return undefined;
    }
    if (!isMotionAllowed()) {
      onDone();
      return undefined;
    }
    void animator.animate({ scale: IMPACT_SCALE });
    const back = setTimeout(() => void animator.animate({ scale: 1 }), IMPACT_MS / 2);
    const end = setTimeout(() => {
      animator.set({ scale: 1 });
      onDone();
    }, IMPACT_MS);
    return () => {
      clearTimeout(back);
      clearTimeout(end);
      animator.set({ scale: 1 });
    };
  }, [active, animator, onDone]);
}
