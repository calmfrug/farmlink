import { useEffect, useLayoutEffect, useRef } from 'react';
import { NavigationType, useLocation, useNavigationType } from 'react-router-dom';
import { hasSavedScroll } from './useScrollRestore';

let titleAwaitsFocus = false;

function mainArea(): HTMLElement | null {
  return document.querySelector<HTMLElement>('[role="main"]');
}

export function useScreenMove(): void {
  const { pathname, key } = useLocation();
  const navigationType = useNavigationType();
  const shown = useRef(pathname);

  useLayoutEffect(() => {
    if (shown.current === pathname) {
      return;
    }
    shown.current = pathname;
    titleAwaitsFocus = navigationType !== NavigationType.Pop;
    const main = mainArea();
    if (main !== null && (titleAwaitsFocus || !hasSavedScroll(key))) {
      main.scrollTop = 0;
    }
  }, [pathname, key, navigationType]);
}

export function useTitleFocus(): void {
  const { pathname } = useLocation();

  useEffect(() => {
    const main = mainArea();
    if (!titleAwaitsFocus || main === null) {
      return;
    }
    titleAwaitsFocus = false;
    if (main !== document.activeElement && main.contains(document.activeElement)) {
      return;
    }
    const title = main.querySelector('h1');
    if (title !== null) {
      title.tabIndex = -1;
    }
    (title ?? main).focus({ preventScroll: true });
  }, [pathname]);
}
