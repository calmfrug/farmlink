import { Pagination as SeedPagination } from '../../seed-design/ui/pagination';

type PaginationProps = { page: number; totalPages: number; onChange: (page: number) => void };

export function Pagination({ page: requested, totalPages, onChange }: PaginationProps) {
  if (totalPages === 0 || (totalPages === 1 && requested <= 1)) {
    return null;
  }
  const page = Math.min(Math.max(requested, 1), totalPages);

  function selectCurrentWhenBeyondLast(event: React.MouseEvent<HTMLElement>): void {
    const label =
      event.target instanceof HTMLElement
        ? event.target.closest('button')?.getAttribute('aria-label')
        : null;
    if (requested !== page && label === String(page)) {
      onChange(page);
    }
  }

  return (
    <SeedPagination
      page={page}
      totalPages={totalPages}
      onPageChange={(next) => onChange(next)}
      onClick={selectCurrentWhenBeyondLast}
      showSinglePage
    />
  );
}
