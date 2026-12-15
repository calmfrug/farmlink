import { useEffect } from 'react';

const SITE = 'farmlink';

export function usePageTitle(title: string) {
  useEffect(() => {
    document.title = `${title} | ${SITE}`;
    return () => {
      document.title = SITE;
    };
  }, [title]);
}
