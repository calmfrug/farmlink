import { useAnimator, useMediaQuery } from '@astryxdesign/core/hooks';
import { VStack } from '@astryxdesign/core/Stack';
import { useLayoutEffect, useRef, type ReactNode } from 'react';

const RISE = 16;
const VISIBLE_RATIO = 0.15;

export function Reveal({ children }: { children: ReactNode }) {
  const ref = useRef<HTMLElement>(null);
  const animator = useAnimator(ref);
  const isReducedMotion = useMediaQuery('(prefers-reduced-motion: reduce)');

  useLayoutEffect(() => {
    const element = ref.current;
    if (isReducedMotion || element === null || typeof IntersectionObserver === 'undefined') {
      return undefined;
    }
    animator.set({ opacity: 0, y: RISE });
    const observer = new IntersectionObserver(
      (entries) => {
        if (entries.some((entry) => entry.isIntersecting)) {
          observer.disconnect();
          void animator.animate({ opacity: 1, y: 0 });
        }
      },
      { threshold: VISIBLE_RATIO },
    );
    observer.observe(element);
    return () => {
      observer.disconnect();
      animator.set({ opacity: 1, y: 0 });
    };
  }, [animator, isReducedMotion]);

  return (
    <VStack ref={ref} width="100%">
      {children}
    </VStack>
  );
}
