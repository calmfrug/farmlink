import { RadioChipItem, RadioChipRoot, ChipLabel } from '../../seed-design/ui/chip';

type FilterChipsProps = {
  label: string;
  options: readonly { value: string; label: string }[];
  value: string;
  onChange: (value: string) => void;
};

export function FilterChips({ label, options, value, onChange }: FilterChipsProps) {
  return (
    <div className="flex flex-wrap items-center gap-2">
      <span className="text-sm text-fg-neutral-muted">{label}</span>
      <RadioChipRoot
        aria-label={label}
        value={value}
        onValueChange={onChange}
        className="flex flex-wrap items-center gap-2"
      >
        {options.map((option) => (
          <RadioChipItem key={option.value} value={option.value}>
            <ChipLabel>{option.label}</ChipLabel>
          </RadioChipItem>
        ))}
      </RadioChipRoot>
    </div>
  );
}
