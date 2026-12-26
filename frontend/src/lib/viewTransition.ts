import { flushSync } from 'react-dom';

const REDUCED_MOTION = '(prefers-reduced-motion: reduce)';

export function withViewTransition(update: () => void): void {
  if (!('startViewTransition' in document) || matchMedia(REDUCED_MOTION).matches) {
    update();
    return;
  }
  document.startViewTransition(() => flushSync(update));
}
