import { ButtonChip, ChipLabel } from '../../seed-design/ui/chip';

type FilterChipsProps = {
  label: string;
  options: readonly { value: string; label: string }[];
  value: string;
  onChange: (value: string) => void;
};

export function FilterChips({ label, options, value, onChange }: FilterChipsProps) {
  return (
    <div role="group" aria-label={label} className="flex flex-wrap items-center gap-2">
      <span className="text-sm text-fg-neutral-muted">{label}</span>
      {options.map((option) => {
        const pressed = option.value === value;
        return (
          <ButtonChip
            key={option.value}
            type="button"
            aria-pressed={pressed}
            {...(pressed ? { 'data-checked': '' } : {})}
            onClick={() => onChange(option.value)}
          >
            <ChipLabel>{option.label}</ChipLabel>
          </ButtonChip>
        );
      })}
    </div>
  );
}
