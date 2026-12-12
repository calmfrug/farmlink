import { TRANSITION } from './styles';

type PaginationProps = { page: number; totalPages: number; onChange: (page: number) => void };

const WINDOW = 2;
const PAGE_BUTTON = `h-9 min-w-9 rounded-xl px-2 text-text-sub tabular-nums hover:bg-tint disabled:opacity-50 ${TRANSITION}`;

export function Pagination({ page: requested, totalPages, onChange }: PaginationProps) {
  if (totalPages === 0 || (totalPages === 1 && requested <= 1)) {
    return null;
  }
  const page = Math.min(Math.max(requested, 1), totalPages);
  const first = Math.max(1, page - WINDOW);
  const last = Math.min(totalPages, page + WINDOW);
  const pages = Array.from({ length: last - first + 1 }, (_, index) => first + index);
  return (
    <nav aria-label="페이지" className="flex items-center gap-1 text-sm">
      <button
        type="button"
        className={PAGE_BUTTON}
        disabled={page <= 1}
        onClick={() => onChange(page - 1)}
      >
        이전
      </button>
      {pages.map((number) => (
        <button
          key={number}
          type="button"
          aria-current={number === page ? 'page' : undefined}
          className={
            number === page
              ? `${PAGE_BUTTON} bg-accent-soft font-semibold text-accent`
              : PAGE_BUTTON
          }
          onClick={() => onChange(number)}
        >
          {number}
        </button>
      ))}
      <button
        type="button"
        className={PAGE_BUTTON}
        disabled={page >= totalPages}
        onClick={() => onChange(page + 1)}
      >
        다음
      </button>
    </nav>
  );
}
