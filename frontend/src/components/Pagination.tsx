import { Pagination as AstryxPagination } from '@astryxdesign/core/Pagination';
import type { MouseEvent } from 'react';

type PaginationProps = {
  page: number;
  totalPages: number;
  isCompact?: boolean;
  onChange: (page: number) => void;
};

export function Pagination({
  page: requested,
  totalPages,
  isCompact = false,
  onChange,
}: PaginationProps) {
  if (totalPages === 0 || (totalPages === 1 && requested <= 1)) {
    return null;
  }
  const page = Math.min(Math.max(requested, 1), totalPages);

  function selectCurrentWhenBeyondLast(event: MouseEvent<HTMLElement>): void {
    const current =
      event.target instanceof HTMLElement
        ? event.target.closest('button')?.getAttribute('aria-current')
        : null;
    if (requested !== page && current === 'page') {
      onChange(page);
    }
  }

  return (
    <AstryxPagination
      page={page}
      totalPages={totalPages}
      variant={isCompact && requested <= totalPages ? 'compact' : 'pages'}
      onChange={onChange}
      onClick={selectCurrentWhenBeyondLast}
      label="페이지"
    />
  );
}
