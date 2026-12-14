import { useId, useState } from 'react';
import {
  ButtonChip,
  ChipLabel,
  RadioChipItem,
  RadioChipRoot,
  ToggleChip,
} from '../../seed-design/ui/chip';

type CodeOption = { code: string; codeName: string };

type MultiChipsProps = {
  label: string;
  options: readonly CodeOption[];
  selected: readonly string[];
  onChange: (next: string[]) => void;
};

function toggled(options: readonly CodeOption[], selected: readonly string[], code: string) {
  const next = new Set(selected);
  if (!next.delete(code)) {
    next.add(code);
  }
  return options.map((option) => option.code).filter((value) => next.has(value));
}

function CodeToggles({ options, selected, onChange }: MultiChipsProps) {
  return (
    <>
      {options.map((option) => (
        <ToggleChip
          key={option.code}
          checked={selected.includes(option.code)}
          onCheckedChange={() => onChange(toggled(options, selected, option.code))}
        >
          <ChipLabel>{option.codeName}</ChipLabel>
        </ToggleChip>
      ))}
    </>
  );
}

export function MultiChips(props: MultiChipsProps) {
  return (
    <div role="group" aria-label={props.label} className="flex flex-wrap items-center gap-2">
      <span aria-hidden="true" className="text-sm text-fg-neutral-muted">
        {props.label}
      </span>
      <CodeToggles {...props} />
    </div>
  );
}

export function MultiChipsMenu(props: MultiChipsProps) {
  const [open, setOpen] = useState(false);
  const panelId = useId();
  return (
    <div className="flex flex-col gap-2">
      <div className="flex flex-wrap items-center gap-2">
        <span aria-hidden="true" className="text-sm text-fg-neutral-muted">
          {props.label}
        </span>
        <ButtonChip
          type="button"
          variant="outlineStrong"
          aria-expanded={open}
          aria-controls={panelId}
          onClick={() => setOpen((current) => !current)}
        >
          <ChipLabel>
            {props.label}{' '}
            {props.selected.length > 0 && (
              <span className="ml-1 tabular-nums">{props.selected.length}</span>
            )}
          </ChipLabel>
        </ButtonChip>
      </div>
      <div
        id={panelId}
        role="group"
        aria-label={`${props.label} 선택`}
        hidden={!open}
        className={`${open ? 'flex' : ''} max-h-40 flex-wrap gap-2 overflow-y-auto`}
      >
        <CodeToggles {...props} />
      </div>
    </div>
  );
}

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
