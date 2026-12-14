import { TextField } from '@seed-design/react';
import type { ComponentPropsWithoutRef } from 'react';
import { Field } from './Field';

type InputProps = Omit<ComponentPropsWithoutRef<'input'>, 'id' | 'className' | 'size'> & {
  label: string;
  error?: string | null;
  hint?: string;
  className?: string;
  size?: 'medium' | 'large';
  mark?: 'required' | 'optional';
  suffix?: string;
};

export function Input({
  label,
  error,
  hint,
  className,
  size = 'large',
  mark,
  suffix,
  'aria-describedby': describedBy,
  ...rest
}: InputProps) {
  return (
    <Field
      label={label}
      error={error}
      hint={hint}
      className={className}
      mark={mark}
      describedBy={describedBy}
    >
      {(control) => (
        <TextField.Root size={size} variant="outline">
          <TextField.Input {...rest} {...control} />
          {suffix !== undefined && <TextField.SuffixText>{suffix}</TextField.SuffixText>}
        </TextField.Root>
      )}
    </Field>
  );
}
