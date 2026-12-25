import { useEffect } from 'react';
import { useTitleFocus } from './screenMove';

const SITE = 'farmlink';

export function usePageTitle(title: string) {
  useTitleFocus();
  useEffect(() => {
    document.title = `${title} | ${SITE}`;
    return () => {
      document.title = SITE;
    };
  }, [title]);
}
