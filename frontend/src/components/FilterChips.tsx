import { MultiSelector } from '@astryxdesign/core/MultiSelector';

type CodeOption = { code: string; codeName: string };

type MultiChipsProps = {
  label: string;
  options: readonly CodeOption[] | null;
  selected: readonly string[];
  onChange: (next: string[]) => void;
};

function ordered(options: readonly CodeOption[], selected: readonly string[]) {
  return options.map((option) => option.code).filter((code) => selected.includes(code));
}

export function MultiChips({ label, options, selected, onChange }: MultiChipsProps) {
  const shown = options ?? selected.map((code) => ({ code, codeName: code }));
  return (
    <MultiSelector
      label={label}
      isLabelHidden
      placeholder={label}
      variant="secondary"
      size="sm"
      isDisabled={options === null}
      options={shown.map((option) => ({ value: option.code, label: option.codeName }))}
      value={ordered(shown, selected)}
      onChange={(next) => onChange(ordered(shown, next))}
      formatValue={(items) => `${label} ${items.length}`}
    />
  );
}
