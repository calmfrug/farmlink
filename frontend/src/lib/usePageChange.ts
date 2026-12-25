import { useSearchParams } from 'react-router-dom';

export function usePageChange(key = 'page'): (page: number) => void {
  const [, setSearch] = useSearchParams();
  return (page) =>
    setSearch((current) => {
      const next = new URLSearchParams(current);
      next.set(key, String(page));
      return next;
    });
}
