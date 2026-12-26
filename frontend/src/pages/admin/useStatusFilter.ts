import { useSearchParams } from 'react-router-dom';

export function useStatusFilter(
  parsed: string | undefined,
  defaultStatus: string,
): [string, (next: string) => void] {
  const [search, setSearch] = useSearchParams();
  const status = search.get('status') === '' ? '' : (parsed ?? defaultStatus);

  function changeStatus(next: string): void {
    setSearch((current) => {
      const params = new URLSearchParams(current);
      params.set('status', next);
      params.delete('page');
      return params;
    });
  }

  return [status, changeStatus];
}
