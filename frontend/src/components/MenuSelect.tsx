import { Selector } from '@astryxdesign/core/Selector';
import type { ReactNode } from 'react';

type MenuSelectProps<Value extends string> = {
  label: string;
  value: Value;
  options: readonly { value: Value; label: string }[];
  icon?: ReactNode;
  variant?: 'secondary' | 'ghost';
  format?: (option: { value: Value; label: string }) => string;
  onChange: (value: Value) => void;
};

export function MenuSelect<Value extends string>({
  label,
  value,
  options,
  icon,
  variant = 'secondary',
  format = (option) => option.label,
  onChange,
}: MenuSelectProps<Value>) {
  return (
    <Selector
      label={label}
      isLabelHidden
      variant={variant}
      size="sm"
      startIcon={icon}
      options={options.map((option) => ({ ...option }))}
      value={value}
      renderValue={(shown) => {
        const option = options.find((candidate) => candidate.value === shown.value);
        return option === undefined ? '' : format(option);
      }}
      onChange={(next) => {
        const option = options.find((candidate) => candidate.value === next);
        if (option !== undefined) {
          onChange(option.value);
        }
      }}
    />
  );
}
