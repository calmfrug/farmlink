import { TRANSITION } from '../../styles';

type Option<T extends string> = { value: T; label: string };

type GlassSegmentedProps<T extends string> = {
  label: string;
  options: readonly Option<T>[];
  value: T;
  onChange: (value: T) => void;
};

const ITEM = `h-9 rounded-full px-4 text-sm font-medium text-text-sub ${TRANSITION}`;
const SELECTED = 'bg-surface font-semibold text-text shadow-sm';

export function GlassSegmented<T extends string>({
  label,
  options,
  value,
  onChange,
}: GlassSegmentedProps<T>) {
  return (
    <div role="group" aria-label={label} className="glass inline-flex rounded-full p-1">
      {options.map((option) => {
        const selected = option.value === value;
        return (
          <button
            key={option.value}
            type="button"
            aria-pressed={selected}
            onClick={() => onChange(option.value)}
            className={selected ? `${ITEM} ${SELECTED}` : ITEM}
          >
            {option.label}
          </button>
        );
      })}
    </div>
  );
}
