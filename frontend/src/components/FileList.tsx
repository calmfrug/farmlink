export type FileListItem = { key: string; name: string; error: string | null };

type FileListProps = {
  label: string;
  items: readonly FileListItem[];
  onRemove: (key: string) => void;
  disabled?: boolean;
};

export function FileList({ label, items, onRemove, disabled = false }: FileListProps) {
  if (items.length === 0) {
    return null;
  }
  return (
    <ul aria-label={label} className="flex flex-col gap-2">
      {items.map((item) => (
        <li
          key={item.key}
          className={`rounded-xl bg-bg px-4 py-3 text-sm ${item.error === null ? '' : 'ring-1 ring-danger'}`}
        >
          <div className="flex items-center justify-between gap-2">
            <span className="break-all text-text">{item.name}</span>
            <button
              type="button"
              aria-label={`${item.name} 삭제`}
              disabled={disabled}
              className="rounded-xl px-2 text-text-sub hover:bg-tint disabled:cursor-not-allowed disabled:opacity-50"
              onClick={() => onRemove(item.key)}
            >
              ×
            </button>
          </div>
          {item.error !== null && <p className="mt-1 text-xs text-danger">{item.error}</p>}
        </li>
      ))}
    </ul>
  );
}
