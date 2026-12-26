import { RadioList, RadioListItem } from '@astryxdesign/core/RadioList';
import { Star } from 'lucide-react';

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
  if (key === 'ArrowRight' || key === 'ArrowDown') {
    return 1;
  }
  return key === 'ArrowLeft' || key === 'ArrowUp' ? -1 : 0;
}

export function StarRating({ value, onChange, disabled = false, error }: StarRatingProps) {
  const invalid = error !== undefined && error !== null && error !== '';
  const tabbable = Math.max(value, MIN);
  return (
    <RadioList
      ref={(group) => {
        if (group === null) {
          return undefined;
        }
        const move = (event: KeyboardEvent) => {
          const step = stepOf(event.key);
          if (step === 0) {
            return;
          }
          event.preventDefault();
          event.stopPropagation();
          if (disabled) {
            return;
          }
          const next = Math.min(Math.max(tabbable + step, MIN), MAX);
          onChange(next);
          group.querySelector<HTMLInputElement>(`input[value="${next}"]`)?.focus();
        };
        group.addEventListener('keydown', move);
        return () => group.removeEventListener('keydown', move);
      }}
      label="별점"
      isLabelHidden
      htmlName="rating"
      orientation="horizontal"
      containerClassName="star-rating"
      value={value >= MIN ? String(value) : ''}
      onChange={(next) => onChange(Number(next))}
      isDisabled={disabled}
      status={invalid ? { type: 'error', message: error } : undefined}
    >
      {STARS.map((star) => (
        <RadioListItem
          key={star}
          value={String(star)}
          aria-label={`${star}점`}
          label={<Star size={40} aria-hidden="true" />}
          className={star <= value ? 'star-on' : undefined}
        />
      ))}
    </RadioList>
  );
}
