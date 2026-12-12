import { useId, useRef, type KeyboardEvent } from 'react';
import { TRANSITION } from './styles';

const MIN = 1;
const MAX = 5;
const STARS = Array.from({ length: MAX }, (_, index) => index + MIN);

type StarRatingProps = {
  value: number;
  onChange: (value: number) => void;
  disabled?: boolean;
  error?: string | null | undefined;
};

function stepOf(key: string): number {
  if (key === 'ArrowRight' || key === 'ArrowUp') {
    return 1;
  }
  return key === 'ArrowLeft' || key === 'ArrowDown' ? -1 : 0;
}

export function StarRating({ value, onChange, disabled = false, error }: StarRatingProps) {
  const errorId = useId();
  const stars = useRef<Record<number, HTMLButtonElement | null>>({});
  const invalid = error !== undefined && error !== null && error !== '';
  const tabbable = Math.max(value, MIN);

  function move(event: KeyboardEvent<HTMLButtonElement>): void {
    const step = stepOf(event.key);
    if (step === 0) {
      return;
    }
    event.preventDefault();
    const next = Math.min(Math.max(tabbable + step, MIN), MAX);
    onChange(next);
    stars.current[next]?.focus();
  }

  return (
    <div>
      <div
        role="radiogroup"
        aria-label="별점"
        aria-invalid={invalid ? true : undefined}
        aria-describedby={invalid ? errorId : undefined}
        className="flex gap-1"
      >
        {STARS.map((star) => (
          <button
            key={star}
            ref={(element) => {
              stars.current[star] = element;
            }}
            type="button"
            name={star === tabbable ? 'rating' : undefined}
            role="radio"
            aria-checked={star === value}
            aria-label={`${star}점`}
            tabIndex={star === tabbable ? 0 : -1}
            disabled={disabled}
            onClick={() => onChange(star)}
            onKeyDown={move}
            className={`h-10 w-10 rounded-xl text-2xl focus-visible:ring-2 focus-visible:ring-accent disabled:cursor-not-allowed disabled:opacity-50 ${TRANSITION} ${star <= value ? 'text-warning' : 'text-border'}`}
          >
            ★
          </button>
        ))}
      </div>
      {invalid && (
        <p id={errorId} className="mt-2 text-sm text-danger">
          {error}
        </p>
      )}
    </div>
  );
}
