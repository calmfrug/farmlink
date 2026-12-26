import { X } from 'lucide-react';
import type { ReactNode } from 'react';

type AppliedChipsProps<Chip extends { text: string }> = {
  chips: readonly Chip[];
  onRemove: (chip: Chip) => void;
  children?: ReactNode;
};

export function AppliedChips<Chip extends { text: string }>({
  chips,
  onRemove,
  children,
}: AppliedChipsProps<Chip>) {
  return (
    <div className="applied-chips">
      {chips.map((chip) => (
        <button
          key={chip.text}
          type="button"
          aria-label={`${chip.text} 조건 지우기`}
          onClick={() => onRemove(chip)}
        >
          {chip.text}
          <X size={16} aria-hidden="true" />
        </button>
      ))}
      {children}
    </div>
  );
}
